package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

class IngestaFaltantesRequisitosTest {

  @Test
  void cerrarOcrGuardaLosFaltantesDelProducto() throws Exception {
    Object fila = fila();
    agregarArchivo(fila, "avaluo.pdf", "AVALUO");

    cerrarOcr(fila, List.of("Certificado historia de dominio", "Papeleta de votación"));

    assertEquals(
        List.of("Certificado historia de dominio", "Papeleta de votación"),
        campo(fila, "faltantesRequisitos"));
  }

  @Test
  void quitarArchivosLimpiaLosFaltantes() throws Exception {
    Object fila = fila();
    agregarArchivo(fila, "avaluo.pdf", "AVALUO");
    cerrarOcr(fila, List.of("Escritura de adquisición"));

    Method limpiar =
        IngestaMasivaEscrituracionService.class.getDeclaredMethod(
            "actualizarEstadoFilaTrasQuitarArchivos", fila.getClass());
    limpiar.setAccessible(true);
    limpiar.invoke(null, fila);

    assertTrue(((List<?>) campo(fila, "faltantesRequisitos")).isEmpty());
  }

  @Test
  void loteViejoSinCampoDeserializaConListaVacia() throws Exception {
    Class<?> clase = Class.forName(IngestaMasivaEscrituracionService.class.getName() + "$Fila");
    ObjectMapper mapper = new ObjectMapper();
    mapper.setVisibility(
        mapper.getDeserializationConfig().getDefaultVisibilityChecker()
            .withFieldVisibility(JsonAutoDetect.Visibility.ANY));

    Object fila =
        mapper.readValue("{\"clientRowId\":\"r1\",\"ocrEstado\":\"LISTO\",\"archivos\":[]}", clase);

    assertTrue(((List<?>) campo(fila, "faltantesRequisitos")).isEmpty());
  }

  private static Object fila() throws Exception {
    Class<?> clase = Class.forName(IngestaMasivaEscrituracionService.class.getName() + "$Fila");
    Constructor<?> ctor = clase.getDeclaredConstructor(String.class, String.class, String.class, String.class, String.class);
    ctor.setAccessible(true);
    return ctor.newInstance("r1", "LEX-TEST", "BIESS", "GUAYAQUIL", "DIGITAL_SEPARADO");
  }

  private static void agregarArchivo(Object fila, String nombre, String tipo) throws Exception {
    Class<?> archivoClase =
        Class.forName(IngestaMasivaEscrituracionService.class.getName() + "$Archivo");
    Method nuevo = archivoClase.getDeclaredMethod("nuevo", String.class, String.class, String.class);
    nuevo.setAccessible(true);
    Object archivo = nuevo.invoke(null, "doc-" + nombre, nombre, tipo);
    @SuppressWarnings("unchecked")
    List<Object> archivos = (List<Object>) campo(fila, "archivos");
    archivos.add(archivo);
  }

  private static void cerrarOcr(Object fila, List<String> faltantes) throws Exception {
    Method cerrar = fila.getClass().getDeclaredMethod("cerrarOcr", List.class);
    cerrar.setAccessible(true);
    cerrar.invoke(fila, faltantes);
  }

  private static Object campo(Object objeto, String nombre) throws Exception {
    Field campo = objeto.getClass().getDeclaredField(nombre);
    campo.setAccessible(true);
    return campo.get(objeto);
  }
}
