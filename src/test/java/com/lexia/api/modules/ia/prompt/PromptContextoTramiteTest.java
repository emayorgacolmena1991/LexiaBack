package com.lexia.api.modules.ia.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/** Todo prompt de análisis del expediente trae la regla de contexto del estudio de títulos. */
class PromptContextoTramiteTest {

  private static final List<String> PROMPTS_ANALISIS =
      List.of(
          "PROMPT_COMPRAVENTA_BIESS",
          "PROMPT_VIVIENDA_TERMINADA",
          "PROMPT_VIV_INDIVIDUAL",
          "PROMPT_VIV_PREFERENCIAL",
          "PROMPT_VIV_SOLIDARIA",
          "PROMPT_VIVIENDA_COMPANIA",
          "PROMPT_VIV_COMPANIA",
          "PROMPT_SUSTITUCION_HIPOTECA",
          "PROMPT_SUSTITUCION",
          "PROMPT_TERRENO_VIVIENDA",
          "PROMPT_DEFAULT");

  @Test
  void todosLosPromptsDeAnalisisTraenLaReglaDelTramite() {
    YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
    yaml.setResources(new ClassPathResource("application.yml"));
    Properties props = yaml.getObject();

    for (String key : PROMPTS_ANALISIS) {
      assertThat(props.getProperty("lexia.prompts." + key))
          .as(key)
          .isNotNull()
          .contains("AÚN NO EXISTE")
          .contains("ESCRITURA ANTECEDENTE")
          .contains("tipoDocumentoFaltante ESCRITURA_ANTECEDENTE")
          .doesNotContain("DOCUMENTO_DEL_TRAMITE");
    }
  }
}
