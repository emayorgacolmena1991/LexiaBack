package com.lexia.api.modules.expedientes.cierre;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;

/**
 * Informe legal final: la plantilla de la abogada ({@code ADICIONALES/informe_legal.xlsx}) con las
 * celdas variables llenas. Solo se cambia el valor de cada celda; estilo, combinaciones e imagen
 * quedan como en la plantilla.
 */
public final class InformeLegal {

  public static final String RECURSO = "templates/escrituracion/ADICIONALES/informe_legal.xlsx";

  /**
   * @param conVendedores false en sustitución de hipoteca (no hay compraventa).
   */
  public record Datos(
      String nip,
      String propietarios,
      String tipoContrato,
      String descripcionInmueble,
      String parroquia,
      String canton,
      String provincia,
      String cuantia,
      String notaria,
      String fechaEscritura,
      String fechaInscripcion,
      String vendedores,
      String observaciones,
      String ciudad,
      String fechaEmision,
      String abogado,
      String registro,
      boolean conVendedores,
      List<String> avisos) {

    public Datos {
      avisos = avisos == null ? List.of() : List.copyOf(avisos);
    }
  }

  /** {@code revisar}: no se pudo separar con seguridad; el texto va tal cual. */
  public record Descripcion(String texto, boolean revisar) {}

  public static final String AVISO_DESCRIPCION =
      "Revise que la descripción no incluya linderos ni área.";

  /** Donde empiezan linderos o área total; desde ahí no va al informe. */
  private static final Pattern MARCA_LINDEROS =
      Pattern.compile(
          "(?iU)\\b(cuyos\\s+linderos|linderos?|alinderad[oa]s?|por\\s+el\\s+(norte|sur|este|oeste)"
              + "|norte\\s*:|(área|area|superficie)\\s+total"
              + "|con\\s+(un|una)\\s+(área|area|superficie)|cuyas\\s+medidas)");

  private static final int MINIMO_DESCRIPCION = 15;

  /** Descripción del inmueble sin linderos ni área total (regla de la abogada). */
  public static Descripcion sinLinderos(String raw) {
    String t = raw == null ? "" : raw.trim();
    Matcher m = MARCA_LINDEROS.matcher(t);
    if (t.isEmpty() || !m.find()) {
      return new Descripcion(t, false);
    }
    String corte =
        t.substring(0, m.start())
            .replaceAll("(?iU)[\\s,;:.\\-–]+$", "")
            .replaceAll("(?iU)\\s+(y|con|que|el cual|la cual)$", "")
            .replaceAll("(?iU)[\\s,;:.\\-–]+$", "");
    return corte.length() < MINIMO_DESCRIPCION ? new Descripcion(t, true) : new Descripcion(corte, false);
  }

  private InformeLegal() {}

  /** Faltante del informe: código estable para la UI y etiqueta legible. */
  public record Faltante(String codigo, String etiqueta) {}

  /** Datos sin los cuales no se genera, en orden del informe. */
  public static List<Faltante> faltantes(Datos d) {
    List<Faltante> out = new ArrayList<>();
    falta(out, d.nip(), "NIP", "NIP");
    falta(out, d.propietarios(), "PROPIETARIOS", "Propietarios / deudores (compradores)");
    falta(out, d.tipoContrato(), "TIPO_CONTRATO", "Tipo de contrato (producto)");
    falta(out, d.descripcionInmueble(), "DESCRIPCION_INMUEBLE", "Descripción del inmueble");
    falta(out, d.parroquia(), "PARROQUIA", "Parroquia");
    falta(out, d.canton(), "CANTON", "Cantón");
    falta(out, d.provincia(), "PROVINCIA", "Provincia");
    falta(out, d.cuantia(), "CUANTIA", "Cuantía (monto del préstamo)");
    falta(out, d.notaria(), "NOTARIA", "Notaría de la escritura nueva");
    falta(out, d.fechaEscritura(), "FECHA_ESCRITURA", "Fecha de la escritura nueva");
    falta(out, d.fechaInscripcion(), "FECHA_INSCRIPCION", "Fecha de inscripción de la escritura nueva");
    if (d.conVendedores()) {
      falta(out, d.vendedores(), "VENDEDORES", "Vendedores");
    }
    falta(out, d.fechaEmision(), "FECHA_EMISION", "Fecha de emisión del informe");
    return out;
  }

  public static byte[] escribir(Datos d) {
    try (InputStream in = new ClassPathResource(RECURSO).getInputStream();
        XSSFWorkbook book = new XSSFWorkbook(in);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XSSFSheet sheet = book.getSheetAt(0);
      poner(sheet, "C4", "NIP: " + v(d.nip()));
      poner(sheet, "C5", "Nombres y Apellidos Propietario del Bien: " + v(d.propietarios()));
      poner(sheet, "C9", v(d.tipoContrato()));
      poner(sheet, "C14", v(d.descripcionInmueble()));
      poner(sheet, "C16", "Parroquia: " + v(d.parroquia()));
      poner(sheet, "C17", "Cantón: " + v(d.canton()));
      poner(sheet, "C18", "Provincia: " + v(d.provincia()));
      poner(sheet, "E21", v(d.cuantia()));
      poner(sheet, "F24", v(d.notaria()));
      poner(sheet, "F25", v(d.fechaEscritura()));
      poner(sheet, "F26", v(d.fechaInscripcion()));
      poner(sheet, "E30", v(d.propietarios()));
      poner(sheet, "E32", d.conVendedores() ? v(d.vendedores()) : "");
      poner(sheet, "E34", "BIESS");
      poner(sheet, "C39", v(d.observaciones()));
      String lugar = v(d.ciudad());
      poner(sheet, "C45", lugar.isEmpty() ? v(d.fechaEmision()) : lugar + ", " + v(d.fechaEmision()));
      String elaborado = "Elaborado por:";
      if (!v(d.abogado()).isEmpty()) {
        elaborado += " Ab. " + v(d.abogado());
        if (!v(d.registro()).isEmpty()) {
          elaborado += "\nReg.Prof. " + v(d.registro());
        }
      }
      poner(sheet, "C53", elaborado);
      book.write(out);
      return out.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException("No se pudo armar el informe legal.", e);
    }
  }

  private static void poner(XSSFSheet sheet, String ref, String valor) {
    CellReference c = new CellReference(ref);
    Row row = sheet.getRow(c.getRow());
    if (row == null) {
      row = sheet.createRow(c.getRow());
    }
    Cell cell = row.getCell(c.getCol());
    if (cell == null) {
      cell = row.createCell(c.getCol());
    }
    cell.setCellValue(valor);
  }

  private static void falta(List<Faltante> out, String valor, String codigo, String etiqueta) {
    if (v(valor).isEmpty()) {
      out.add(new Faltante(codigo, etiqueta));
    }
  }

  private static String v(String s) {
    return s == null ? "" : s.trim();
  }
}
