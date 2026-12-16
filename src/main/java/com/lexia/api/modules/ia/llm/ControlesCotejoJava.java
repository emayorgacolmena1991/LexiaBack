package com.lexia.api.modules.ia.llm;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Controles deterministas (reglas JAVA y la parte JAVA de las MIXTA) para las reglas activas del
 * tenant. La severidad de cada observación es la {@code severidad_base} de su regla. Si falta un
 * dato que el control necesita, no observa. R01 y R02 no generan observación: ya están en el panel
 * de vigencias.
 */
@Service
public class ControlesCotejoJava {

  public static final String R04 = "R04";
  public static final String R05 = "R05";
  public static final String R11 = "R11";
  public static final String R12 = "R12";
  public static final String R14 = "R14";
  public static final String R15 = "R15";
  public static final String R18 = "R18";
  static final String PRODUCTO_PREFERENCIAL = "VIV_TERMINADA_PREF";
  /** Avalúo máximo de vivienda preferencial, en SBU. */
  static final double AVALUO_MAX_PREF_SBU = 228.42;
  static final String TIPO_PODER = "PODER";
  static final String TIPO_RAZON_VIGENCIA_PODER = "RAZON_VIGENCIA_PODER";
  static final double AREA_MAX_URBANA_M2 = 5_000;
  static final double AREA_MAX_RURAL_M2 = 10_000;
  static final double FACTOR_AVALUO_SALDO = 1.25;
  private static final Pattern DIEZ_DIGITOS = Pattern.compile("\\d{10}");
  private static final Pattern NO_ALFANUM = Pattern.compile("[^A-Za-z0-9]");
  static final int MIN_DIGITOS_PREFIJO = 6;

  private final ReglasCotejoService reglas;
  private final double sbu;

  public ControlesCotejoJava(
      ReglasCotejoService reglas, @Value("${lexia.sbu}") double sbu) {
    if (sbu <= 0) {
      throw new IllegalStateException("lexia.sbu debe ser mayor que 0");
    }
    this.reglas = reglas;
    this.sbu = sbu;
  }

  /** Observaciones de los controles activos; evidencia "campo: valor" del documento. */
  public List<Observacion> evaluar(
      UUID tenantId,
      String productCode,
      String canton,
      Collection<String> condicionesConfirmadas,
      List<DocumentoExtraido> docs) {
    Map<String, ReglasCotejoService.Regla> activos =
        activos(tenantId, productCode, canton, condicionesConfirmadas);
    List<Observacion> out = new ArrayList<>();
    if (activos.containsKey(R04)) {
      out.addAll(cedulas(docs, activos.get(R04)));
    }
    if (activos.containsKey(R05)) {
      out.addAll(claveCatastral(docs, activos.get(R05)));
    }
    if (activos.containsKey(R11)) {
      out.addAll(poderesSinRazon(docs, activos.get(R11)));
    }
    if (activos.containsKey(R12)) {
      out.addAll(superficie(docs, activos.get(R12)));
    }
    if (activos.containsKey(R14)) {
      out.addAll(avaluoFrenteSaldo(docs, activos.get(R14)));
    }
    if (activos.containsKey(R15) && PRODUCTO_PREFERENCIAL.equals(productCode)) {
      out.addAll(avaluoPreferencial(docs, activos.get(R15), AVALUO_MAX_PREF_SBU * sbu));
    }
    if (activos.containsKey(R18)) {
      out.addAll(construccion(docs, activos.get(R18)));
    }
    return out;
  }

  private Map<String, ReglasCotejoService.Regla> activos(
      UUID tenantId, String productCode, String canton, Collection<String> condiciones) {
    Map<String, ReglasCotejoService.Regla> out = new HashMap<>();
    for (String decide : List.of(ReglasCotejoService.DECIDE_JAVA, ReglasCotejoService.DECIDE_MIXTA)) {
      for (ReglasCotejoService.Regla r :
          reglas.activas(tenantId, productCode, canton, decide, condiciones)) {
        out.put(r.codigo(), r);
      }
    }
    return out;
  }

  /** Dígito verificador de la cédula ecuatoriana (provincia 01-24 o 30, tercer dígito menor que 6). */
  public static boolean cedulaValida(String raw) {
    if (raw == null || !DIEZ_DIGITOS.matcher(raw.trim()).matches()) {
      return false;
    }
    String s = raw.trim();
    int provincia = Integer.parseInt(s.substring(0, 2));
    if (!((provincia >= 1 && provincia <= 24) || provincia == 30)) {
      return false;
    }
    if (s.charAt(2) - '0' >= 6) {
      return false;
    }
    int suma = 0;
    for (int i = 0; i < 9; i++) {
      int d = (s.charAt(i) - '0') * (i % 2 == 0 ? 2 : 1);
      suma += d > 9 ? d - 9 : d;
    }
    return (10 - suma % 10) % 10 == s.charAt(9) - '0';
  }

  private static List<Observacion> cedulas(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    List<Observacion> out = new ArrayList<>();
    for (DocumentoExtraido d : docs) {
      if (d.documentoId() == null || !"CEDULA".equalsIgnoreCase(String.valueOf(d.tipoDocumento()))) {
        continue;
      }
      String valor = texto(d.datosClave().get("numeroIdentificacion"));
      if (valor != null && DIEZ_DIGITOS.matcher(valor).matches() && !cedulaValida(valor)) {
        out.add(
            observacion(
                regla,
                "La cédula no cumple el dígito verificador.",
                d.documentoId(),
                List.of(),
                "numeroIdentificacion: " + valor));
      }
    }
    return out;
  }

  /**
   * Clave catastral: la misma clave con otro formato no observa. Esquemas distintos (letras o
   * segmentos muy distintos, p. ej. registral y municipal) los juzga la IA con R05. Una observación
   * por caso: la primera clave que no coincide con la de referencia (el primer documento).
   */
  private static List<Observacion> claveCatastral(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    String refValor = null;
    String docRef = null;
    for (DocumentoExtraido d : docs) {
      String valor = claveValida(texto(d.datosClave().get("claveCatastral")));
      if (d.documentoId() == null || valor == null) {
        continue;
      }
      if (refValor == null) {
        refValor = valor;
        docRef = d.documentoId();
        continue;
      }
      if (mismoEsquema(refValor, valor) && !mismaClave(refValor, valor)) {
        return List.of(
            observacionRevisar(
                regla,
                "La clave catastral no coincide entre documentos.",
                d.documentoId(),
                List.of(docRef),
                "claveCatastral: " + refValor + " vs " + valor));
      }
    }
    return List.of();
  }

  /** Clave sin separadores ni ceros a la izquierda de su bloque: solo dígitos y letras. */
  static String claveNormalizada(String valor) {
    return NO_ALFANUM.matcher(valor).replaceAll("").toUpperCase(Locale.ROOT).replaceFirst("^0+(?=.)", "");
  }

  /** Null si no es una clave: vacía, "NO REGISTRA" o "S/N". */
  private static String claveValida(String valor) {
    if (valor == null) {
      return null;
    }
    String v = valor.trim().toUpperCase(Locale.ROOT);
    if (v.contains("NO REGISTRA") || v.equals("S/N") || claveNormalizada(valor).isEmpty()) {
      return null;
    }
    return valor;
  }

  /** Igual, o una es prefijo/sufijo de la otra (con al menos 6 dígitos, para no igualar claves cortas). */
  private static boolean mismaClave(String a, String b) {
    String na = claveNormalizada(a);
    String nb = claveNormalizada(b);
    if (na.equals(nb)) {
      return true;
    }
    boolean aEsCorta = na.length() <= nb.length();
    String corta = aEsCorta ? na : nb;
    String larga = aEsCorta ? nb : na;
    return corta.length() >= MIN_DIGITOS_PREFIJO
        && (larga.startsWith(corta) || larga.endsWith(corta));
  }

  /** Mismo esquema: ambas con letras o sin letras, y con número de segmentos a menos de 3 de diferencia. */
  private static boolean mismoEsquema(String a, String b) {
    boolean letrasA = a.chars().anyMatch(Character::isLetter);
    boolean letrasB = b.chars().anyMatch(Character::isLetter);
    return letrasA == letrasB && Math.abs(segmentos(a) - segmentos(b)) < 3;
  }

  private static int segmentos(String valor) {
    return (int) Arrays.stream(valor.trim().split("[^A-Za-z0-9]+")).filter(s -> !s.isEmpty()).count();
  }

  /** Observación para revisión humana: severidad MEDIUM fija, requiereRevision=true. */
  private static Observacion observacionRevisar(
      ReglasCotejoService.Regla regla,
      String mensaje,
      String documentoId,
      List<String> relacionados,
      String evidencia) {
    return new Observacion(
        regla.codigo(), "MEDIUM", mensaje, documentoId, relacionados, null, regla.codigo(),
        evidencia, null, true);
  }

  /** Poder con más de un año de emisión sin ningún documento de razón de vigencia en el expediente. */
  private static List<Observacion> poderesSinRazon(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    boolean hayRazon =
        docs.stream()
            .anyMatch(d -> TIPO_RAZON_VIGENCIA_PODER.equalsIgnoreCase(String.valueOf(d.tipoDocumento())));
    if (hayRazon) {
      return List.of();
    }
    LocalDate hoy = LocalDate.now(ExpedienteCompletoLlmService.ZONA_ANALISIS);
    List<Observacion> out = new ArrayList<>();
    for (DocumentoExtraido d : docs) {
      if (d.documentoId() == null || !TIPO_PODER.equalsIgnoreCase(String.valueOf(d.tipoDocumento()))) {
        continue;
      }
      LocalDate emision = fecha(texto(d.datosClave().get("fechaEmision")));
      if (emision != null && emision.plusYears(1).isBefore(hoy)) {
        out.add(
            observacion(
                regla,
                "El poder tiene más de un año y no consta la razón de vigencia.",
                d.documentoId(),
                List.of(),
                "fechaEmision: " + emision));
      }
    }
    return out;
  }

  /** Área de terreno frente al máximo de la zona (ficha catastral). Sin zona o sin área, no observa. */
  private static List<Observacion> superficie(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    String zona = null;
    Double area = null;
    DocumentoExtraido docArea = null;
    for (DocumentoExtraido d : docs) {
      String z = texto(d.datosClave().get("zona"));
      if (zona == null && ("URBANA".equalsIgnoreCase(z) || "RURAL".equalsIgnoreCase(z))) {
        zona = z.toUpperCase(Locale.ROOT);
      }
      Double a = numero(d.datosClave().get("areaTerreno"));
      if (area == null && a != null && d.documentoId() != null) {
        area = a;
        docArea = d;
      }
    }
    if (zona == null || area == null) {
      return List.of();
    }
    double max = "URBANA".equals(zona) ? AREA_MAX_URBANA_M2 : AREA_MAX_RURAL_M2;
    if (area <= max) {
      return List.of();
    }
    return List.of(
        observacion(
            regla,
            "El área de terreno supera el máximo para zona " + zona.toLowerCase(Locale.ROOT) + ".",
            docArea.documentoId(),
            List.of(),
            "areaTerreno: " + area));
  }

  /** Avalúo frente al saldo de la deuda: avalúo ≥ 1,25 × saldo. Sin saldo o sin avalúo, no observa. */
  private static List<Observacion> avaluoFrenteSaldo(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    Double saldo = null;
    Double avaluo = null;
    DocumentoExtraido docAvaluo = null;
    for (DocumentoExtraido d : docs) {
      if (saldo == null) {
        saldo = numero(d.datosClave().get("saldoDeuda"));
      }
      Double a = numero(d.datosClave().get("avaluo"));
      if (avaluo == null && a != null && d.documentoId() != null) {
        avaluo = a;
        docAvaluo = d;
      }
    }
    if (saldo == null || avaluo == null || saldo <= 0 || avaluo >= FACTOR_AVALUO_SALDO * saldo) {
      return List.of();
    }
    return List.of(
        observacion(
            regla,
            "El avalúo es menor al 125 % del saldo de la deuda.",
            docAvaluo.documentoId(),
            List.of(),
            "avaluo: " + avaluo + "; saldoDeuda: " + saldo));
  }

  /** Avalúo de vivienda preferencial frente al límite en USD. Sin avalúo legible, no observa. */
  private static List<Observacion> avaluoPreferencial(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla, double limite) {
    for (DocumentoExtraido d : docs) {
      Double avaluo = numero(d.datosClave().get("avaluo"));
      if (avaluo != null && d.documentoId() != null) {
        if (avaluo <= limite) {
          return List.of();
        }
        return List.of(
            observacion(
                regla,
                "El avalúo supera el máximo de vivienda preferencial (228,42 SBU).",
                d.documentoId(),
                List.of(),
                "avaluo: " + avaluo + "; límite: " + limite));
      }
    }
    return List.of();
  }

  /** R18: observa solo si un documento dice expresamente tipoInmueble LOTE o areaConstruccion 0. */
  private static List<Observacion> construccion(
      List<DocumentoExtraido> docs, ReglasCotejoService.Regla regla) {
    for (DocumentoExtraido d : docs) {
      if (d.documentoId() == null) {
        continue;
      }
      String tipo = texto(d.datosClave().get("tipoInmueble"));
      Double area = numero(d.datosClave().get("areaConstruccion"));
      if ("LOTE".equalsIgnoreCase(tipo)) {
        return List.of(
            observacion(
                regla,
                "El documento describe el inmueble como lote, sin construcción; el producto exige vivienda.",
                d.documentoId(),
                List.of(),
                "tipoInmueble: " + tipo));
      }
      if (area != null && area == 0) {
        return List.of(
            observacion(
                regla,
                "El documento indica área de construcción 0; el producto exige vivienda con construcción.",
                d.documentoId(),
                List.of(),
                "areaConstruccion: 0"));
      }
    }
    return List.of();
  }

  private static Observacion observacion(
      ReglasCotejoService.Regla regla,
      String mensaje,
      String documentoId,
      List<String> relacionados,
      String evidencia) {
    return new Observacion(
        regla.codigo(),
        regla.severidadBase(),
        mensaje,
        documentoId,
        relacionados,
        null,
        regla.codigo(),
        evidencia,
        null,
        false);
  }

  private static LocalDate fecha(String v) {
    if (v == null) {
      return null;
    }
    try {
      return LocalDate.parse(v);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** Número del JSON del LLM; null si no es número (no se observa sobre un dato ilegible). */
  private static Double numero(Object v) {
    String s = texto(v);
    if (s == null) {
      return null;
    }
    try {
      return Double.valueOf(s.replace(",", "."));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String texto(Object v) {
    if (v == null) {
      return null;
    }
    String s = String.valueOf(v).trim();
    return StringUtils.hasText(s) && !"NO_CONSTA".equalsIgnoreCase(s) ? s : null;
  }
}
