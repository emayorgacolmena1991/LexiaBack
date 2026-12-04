package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lexia.api.modules.expedientes.documentos.IngestionMode;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class IngestaTipoDeTest {

  @Test
  void sinTipoDevuelveNullSinLanzar() throws Exception {
    assertNull(tipoDe(fila("DIGITAL_SEPARADO"), null, "scan001.pdf"));
    assertNull(tipoDe(fila("DIGITAL_SEPARADO"), "  ", "scan001.pdf"));
  }

  @Test
  void conTipoLoRecorta() throws Exception {
    assertEquals("ESCRITURA", tipoDe(fila("DIGITAL_SEPARADO"), " ESCRITURA ", "a.pdf"));
  }

  @Test
  void papeletaSinTipoSigueSiendoPapeleta() throws Exception {
    assertEquals("PAPELETA", tipoDe(fila("DIGITAL_SEPARADO"), null, "Papeleta_votacion.pdf"));
  }

  @Test
  void fisicoIgnoraElTipo() throws Exception {
    assertEquals(
        IngestionMode.EXPEDIENTE_FISICO_ESCANEADO,
        tipoDe(fila(IngestionMode.FISICO_ESCANEADO.name()), null, "x.pdf"));
  }

  private static Object fila(String ingestionMode) throws Exception {
    Class<?> clase = Class.forName(IngestaMasivaEscrituracionService.class.getName() + "$Fila");
    Constructor<?> ctor = clase.getDeclaredConstructor();
    ctor.setAccessible(true);
    Object fila = ctor.newInstance();
    Field campo = clase.getDeclaredField("ingestionMode");
    campo.setAccessible(true);
    campo.set(fila, ingestionMode);
    return fila;
  }

  private static String tipoDe(Object fila, String tipo, String nombre) throws Exception {
    Method metodo =
        IngestaMasivaEscrituracionService.class.getDeclaredMethod(
            "tipoDe", fila.getClass(), String.class, String.class);
    metodo.setAccessible(true);
    return (String) metodo.invoke(null, fila, tipo, nombre);
  }
}
