package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioExcel.Oficio;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Importar dos veces el mismo Excel: no duplica oficios ni vínculos, y conserva los números repetidos
 * de la matriz (mismo número en dos sucursales = dos oficios, ambos a revisión).
 */
class CoactivaOficioReimportTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();

  /** Almacén en memoria que hace de la tabla coactiva_oficio y de coactiva_oficio_expediente. */
  private final List<CoactivaOficio> oficiosGuardados = new ArrayList<>();
  private final List<CoactivaOficioExpediente> vinculosGuardados = new ArrayList<>();

  private CoactivaOficioImportService servicio() {
    CoactivaOficioRepository oficios = mock(CoactivaOficioRepository.class);
    CoactivaOficioExpedienteRepository vinculos = mock(CoactivaOficioExpedienteRepository.class);
    CoactivaOficioEmbargoRepository lineas = mock(CoactivaOficioEmbargoRepository.class);
    CoactivaOficinaRepository oficinas = mock(CoactivaOficinaRepository.class);
    CoactivaOficina portoviejo = mock(CoactivaOficina.class);
    when(portoviejo.getCodigo()).thenReturn("PORTOVIEJO");
    when(portoviejo.getNombre()).thenReturn("Portoviejo");
    CoactivaOficina manta = mock(CoactivaOficina.class);
    when(manta.getCodigo()).thenReturn("MANTA");
    when(manta.getNombre()).thenReturn("Manta");
    when(oficinas.findByTenantIdOrderBySortOrderAscNombreAsc(tenant)).thenReturn(List.of(portoviejo, manta));

    when(oficios.findByTenantIdAndOrigenAndClaveImportacionIn(eq(tenant), eq(CoactivaOficio.IMPORTADO), anyCollection()))
        .thenAnswer(i -> {
          Collection<String> claves = i.getArgument(2);
          return oficiosGuardados.stream().filter(o -> claves.contains(o.getClaveImportacion())).toList();
        });
    when(oficios.save(any())).thenAnswer(i -> {
      CoactivaOficio o = i.getArgument(0);
      if (!oficiosGuardados.contains(o)) oficiosGuardados.add(o);
      return o;
    });
    when(vinculos.findByTenantIdAndOficioIdIn(eq(tenant), anyCollection())).thenAnswer(i -> {
      Collection<UUID> ids = i.getArgument(1);
      return vinculosGuardados.stream().filter(v -> ids.contains(v.getOficioId())).toList();
    });
    when(vinculos.saveAll(any())).thenAnswer(i -> {
      Iterable<CoactivaOficioExpediente> lista = i.getArgument(0);
      lista.forEach(vinculosGuardados::add);
      return List.of();
    });

    return new CoactivaOficioImportService(
        mock(AuthorizationService.class), oficios, vinculos, lineas, oficinas,
        mock(CoactivaExpedienteRepository.class), mock(CoactivaParticipanteRepository.class),
        mock(CoactivaOficioSugerencias.class), "America/Guayaquil");
  }

  private static CoactivaOficioExcel.Lectura matriz() {
    List<CoactivaOficioExcel.Fila> filas =
        List.of(
            CoactivaOficioImportServiceTest.fila("SB 2026", 3, "0001-2026-MXBM-SB-BANECUADOR B.P.", null,
                LocalDate.of(2026, 1, 9), "PORTOVIEJO", null),
            // Mismo número en Manta, con otro trámite: repetido real.
            CoactivaOficioImportServiceTest.fila("SB 2026", 4, "0001-2026-MXBM-SB-BANECUADOR B.P.", null,
                LocalDate.of(2026, 1, 13), "MANTA", null),
            CoactivaOficioImportServiceTest.fila("SB 2026", 5, "0002-2026-MXBM-SB-BANECUADOR B.P.", null,
                LocalDate.of(2026, 1, 13), "PORTOVIEJO", null));
    return new CoactivaOficioExcel.Lectura(
        CoactivaOficioExcel.agrupar(filas, Map.of("SB 2026", "SB")), List.of(), List.of());
  }

  @Test
  void importarDosVecesNoDuplicaYConservaLosRepetidos() {
    CoactivaOficioImportService s = servicio();

    CoactivaOficioImportService.Reporte primera = s.importar(tenant, usuario, matriz(), false);
    int oficiosTrasPrimera = oficiosGuardados.size();
    int vinculosTrasPrimera = vinculosGuardados.size();
    assertEquals(3, primera.nuevos());
    assertEquals(0, primera.actualizados());

    CoactivaOficioImportService.Reporte segunda = s.importar(tenant, usuario, matriz(), false);
    assertEquals(0, segunda.nuevos(), "la segunda importación no crea oficios");
    assertEquals(3, segunda.actualizados());
    assertEquals(oficiosTrasPrimera, oficiosGuardados.size());
    assertEquals(vinculosTrasPrimera, vinculosGuardados.size(), "tampoco repite vínculos");

    // Los dos 0001 siguen: uno en Portoviejo y otro en Manta, ambos a revisión.
    List<CoactivaOficio> repetidos =
        oficiosGuardados.stream().filter(o -> o.getNumeroNormalizado().startsWith("0001-2026-MXBM-SB")).toList();
    assertEquals(2, repetidos.size());
    assertEquals(2, repetidos.stream().map(CoactivaOficio::getOficinaCodigo).distinct().count());
    assertTrue(repetidos.stream().allMatch(CoactivaOficio::isRevision));
    assertEquals(2, segunda.repetidos(), "los dos avisos de repetido se repiten en cada importación");
  }
}
