package com.lexia.api.modules.notary.municipal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MunicipalCodigoCatastralResolverTest {

  @Mock private ExtractedDataRepository extracted;
  @InjectMocks private MunicipalCodigoCatastralResolver resolver;

  @Test
  void normalizaCodigoCatastral() {
    assertThat(MunicipalCodigoCatastralResolver.normalizeCatastral(" 09-01-123 456 "))
        .isEqualTo("09-01-123456");
  }

  @Test
  void resuelveDesdeExtractedData() {
    UUID tenant = UUID.randomUUID();
    UUID caso = UUID.randomUUID();
    ExtractedData row =
        ExtractedData.create(tenant, caso, "inmueble.claveCatastral", "0901-000-123", "inmueble");
    when(extracted.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caso, tenant)).thenReturn(List.of(row));
    assertThat(resolver.resolve(tenant, caso)).contains("0901-000-123");
  }
}