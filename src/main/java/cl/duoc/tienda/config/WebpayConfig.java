package cl.duoc.tienda.config;

import cl.transbank.common.IntegrationApiKeys;
import cl.transbank.common.IntegrationType;
import cl.transbank.webpay.common.WebpayOptions;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebpayConfig {

    private static final String COMMERCE_CODE = "597055555532";

    @Bean
    WebpayPlus.Transaction webpayPlusTransaction() {
        WebpayOptions options = new WebpayOptions(
                COMMERCE_CODE,
                IntegrationApiKeys.WEBPAY,
                IntegrationType.TEST
        );
        return new WebpayPlus.Transaction(options);
    }
}
