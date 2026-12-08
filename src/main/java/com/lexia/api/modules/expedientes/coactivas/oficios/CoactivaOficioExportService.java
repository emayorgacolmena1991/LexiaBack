package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.time.LocalDate;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Excel con el mismo formato de la matriz NUMERO DE OFICIOS: una pestaña por tipo, con sus títulos y columnas.
 * Solo se leen los encabezados de la matriz real; las filas salen de Lexia.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioExportService {

  /** Pestaña de la matriz. {@code titulo} nulo: la cabecera va en la fila 1 (como EMBARGOS y bienes inmuebles). */
  private record Pestana(
      String nombre, String titulo, Set<String> tipos, List<String> cabecera, Function<OficioItem, List<List<Object>>> filas) {}

  /** Pestañas que llevan CEDULA: índice de la columna dentro de las filas (sin el ITEM). */
  private static final Map<String, Integer> CEDULA_POR_PESTANA = Map.of("LEVANTAMIENTO SEPS Y SB", 4, "EMBARGOS", 3);

  private static final List<Pestana> PESTANAS = List.of(
      new Pestana("SB {anio}", "OFICIOS SUPERINTENDENCIA DE BANCOS", Set.of("SB"),
          List.of("ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "OBJETIVO DE LA MEDIDA CAUTELAR", "SUCURSAL",
              "PROVINCIA", "NUMERO DE TRAMITE", "FECHA DE OFICIO", "FECHA DE ENVIO A SB"),
          o -> una(o.numero(), procesoOFecha(o), o.objetivo(), o.sucursal(), o.provincia(), o.nroTramite(), o.fechaOficio(),
              o.fechaEnvio())),
      new Pestana("SEPS {anio}", "OFICIOS SUPERINTENDENCIA DE ECONOMIA POPULAR Y SOLIDARIA", Set.of("SEPS"),
          List.of("ITEM", "NRO. OFICIO", "FECHA PROVIDENCIA/ PROCESO", "OBJETIVO DE LA MEDIDA CAUTELAR", "SUCURSAL", "PROVINCIA",
              "NUMERO DE TRAMITE", "FECHA DE OFICIO", "FECHA DE ENVIO A SEPS"),
          o -> una(o.numero(), procesoOFecha(o), o.objetivo(), o.sucursal(), o.provincia(), o.nroTramite(), o.fechaOficio(),
              o.fechaEnvio())),
      new Pestana("LEVANTAMIENTO SEPS Y SB", "OFICIOS SUPERINTENDENCIA DE BANCOS", Set.of("LEV"),
          List.of("ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "OBJETIVO DE LA MEDIDA CAUTELAR", "COACTIVADO",
              "CEDULA", "SUCURSAL", "PROVINCIA", "INSTITUCION FINANCIERA", "NUMERO DE TRAMITE", "FECHA DE OFICIO", "FECHA DE ENVIO A SB"),
          o -> una(o.numero(), procesoOFecha(o), o.objetivo(), o.coactivado(), null, o.sucursal(), o.provincia(),
              o.entidadDestino(), o.nroTramite(), o.fechaOficio(), o.fechaEnvio())),
      new Pestana("EMBARGOS", null, Set.of("EMB"),
          List.of("ITEM", "NRO. OFICIO", "NUMERO DE PROCESO", "COACTIVADO", "CEDULA", "OBJETIVO DE LA MEDIDA CAUTELAR",
              "MONTO DEL EMBARGO", "ENTIDAD FINANCIERA", "NUMERO DE OFICIO", "NUMERO DE CUENTA", "SUCURSAL", "PROVINCIA",
              "N. DE TRAMITE", "FECHA DE OFICIO", "FECHA DE ENVIO", "FUERON TRANSFERIDOS LOS VALORES", "GESTIONES"),
          CoactivaOficioExportService::filasEmbargo),
      new Pestana("MDT {anio}", "OFICIOS SUPERINTENDENCIA DE MINISTERIO DE TRABAJO", Set.of("MDT"),
          List.of("ITEM", "NRO. OFICIO", "FECHA PROVIDENCIA", "NUMERO DE PROCESO/", "COACTIVADO", "OBJETIVO DE LA MEDIDA CAUTELAR",
              "SUCURSAL", "PROVINCIA", "FECHA ENVÍO DE OFICIO DE ANTE MDT", "NRO. OFICIO RECIBIDO MDT",
              "FECHA RESPUESTA A OFICIO DE SOLICITUD DE MEDIDAS CAUTELARES ANTE MDT"),
          o -> una(o.numero(), o.fechaProvidencia(), o.proceso(), o.coactivado(), o.objetivo(), o.sucursal(), o.provincia(),
              o.fechaEnvio(), o.respuestaNumero(), o.respuestaFecha())),
      new Pestana("ANT, EMOV, ATM, CTE {anio}", "OFICIOS SUPERINTENDENCIA DE AGENCIA NACIONAL DE TRÁNSITO",
          Set.of("ANT", "EMOV", "ATM", "CTE"),
          List.of("ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "OBJETIVO DE LA MEDIDA CAUTELAR", "SUCURSAL",
              "PROVINCIA", "FECHA ENVÍO DE OFICIO DE SOLICITUD DE RETENCIONES ANTE LA ANT, EMOV, ATM, CTE, etc.",
              "NRO. OFICIO RECIBIDO (RESPUESTA A OFICIO DE SOLICITUD DE RETENCIONES ANTE LA ANT, EMOV, ATM, CTE, etc.)",
              "FECHA RESPUESTA A OFICIO DE SOLICITUD DE MEDIDAS CAUTELARES ANTE LA ANT, EMOV, ATM, CTE, etc."),
          o -> una(o.numero(), procesoOFecha(o), o.objetivo(), o.sucursal(), o.provincia(), o.fechaEnvio(), o.respuestaNumero(),
              o.respuestaFecha())),
      new Pestana("EMB. BIENES INMUEBLE", null, Set.of("EBI"),
          List.of("ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "COACTIVADO", "OBJETIVO DE LA MEDIDA CAUTELAR",
              "UEC", "PROVINCIA", "ENTIDAD A LA QUE SE DIRIGE", "FECHA DE RECIBIDO"),
          o -> una(o.numero(), procesoOFecha(o), o.coactivado(), o.objetivo(), o.sucursal(), o.provincia(), o.entidadDestino(),
              o.respuestaFecha())));

  /** Excel de los oficios del año (y oficina, si se elige). Los permisos los comprueba el listado del servicio. */
  private final CoactivaOficioService oficios;

  public CoactivaOficioExportService(CoactivaOficioService oficios) {
    this.oficios = oficios;
  }

  @Transactional(readOnly = true)
  public byte[] exportar(int anio, String oficina) {
    List<OficioItem> lista =
        oficios.listar(anio, null, oficina, false).stream()
            .sorted(Comparator.comparing(OficioItem::secuencial, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    Map<UUID, String> cedulas = oficios.cedulasPrincipales(lista);
    try (XSSFWorkbook libro = new XSSFWorkbook(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
      CellStyle estiloFecha = libro.createCellStyle();
      estiloFecha.setDataFormat(libro.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd"));
      for (Pestana p : PESTANAS) {
        Sheet hoja = libro.createSheet(p.nombre().replace("{anio}", String.valueOf(anio)));
        int fila = 0;
        if (p.titulo() != null) {
          hoja.createRow(fila++).createCell(0).setCellValue(p.titulo());
        }
        Row cabecera = hoja.createRow(fila++);
        for (int i = 0; i < p.cabecera().size(); i++) {
          cabecera.createCell(i).setCellValue(p.cabecera().get(i));
        }
        int item = 0;
        Integer colCedula = CEDULA_POR_PESTANA.get(p.nombre());
        for (OficioItem o : lista) {
          if (!p.tipos().contains(o.tipo())) {
            continue;
          }
          String cedula = colCedula == null ? null : cedulas.get(o.id());
          for (List<Object> valores : p.filas().apply(o)) {
            List<Object> fila2 = valores;
            if (cedula != null) {
              fila2 = new ArrayList<>(valores);
              fila2.set(colCedula, cedula);
            }
            Row r = hoja.createRow(fila++);
            r.createCell(0).setCellValue(++item);
            for (int i = 0; i < fila2.size(); i++) {
              escribir(r.createCell(i + 1), fila2.get(i), estiloFecha);
            }
          }
        }
      }
      libro.write(salida);
      return salida.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<List<Object>> una(Object... valores) {
    return List.of(Arrays.asList(valores));
  }

  private static Object procesoOFecha(OficioItem o) {
    return o.proceso() != null && !o.proceso().isBlank() ? o.proceso() : o.fechaProvidencia();
  }

  /** Una fila por línea de embargo; sin líneas, una fila con los datos del oficio. */
  private static List<List<Object>> filasEmbargo(OficioItem o) {
    if (o.lineas() == null || o.lineas().isEmpty()) {
      return una(o.numero(), o.proceso(), o.coactivado(), null, o.objetivo(), null, null, null, null, o.sucursal(), o.provincia(),
          null, o.fechaOficio(), null, null, null);
    }
    return o.lineas().stream()
        .map((LineaItem l) -> Arrays.<Object>asList(o.numero(), o.proceso(), o.coactivado(), null, o.objetivo(), l.monto(),
            l.entidadFinanciera(), l.oficioBanco(), l.cuentas(), o.sucursal(), o.provincia(), l.nroTramite(), o.fechaOficio(),
            l.fechaEnvio(), siNo(l.transferido()), l.gestion()))
        .toList();
  }

  private static String siNo(Boolean valor) {
    return valor == null ? null : (valor ? "SI" : "NO");
  }

  private static void escribir(Cell celda, Object valor, CellStyle estiloFecha) {
    if (valor == null) {
      return;
    }
    if (valor instanceof LocalDate d) {
      celda.setCellValue(Date.from(d.atStartOfDay(ZoneOffset.UTC).toInstant()));
      celda.setCellStyle(estiloFecha);
    } else if (valor instanceof Number n) {
      celda.setCellValue(n.doubleValue());
    } else {
      celda.setCellValue(valor.toString());
    }
  }
}
