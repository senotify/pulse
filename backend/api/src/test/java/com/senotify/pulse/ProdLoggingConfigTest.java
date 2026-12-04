package com.senotify.pulse;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class ProdLoggingConfigTest {

    @Test
    void prodProfileSwitchesConsoleLoggingToJson() throws Exception {
        PropertySource<?> prod = new YamlPropertySourceLoader()
                .load("prod", new ClassPathResource("application-prod.yml")).get(0);
        assertThat(prod.getProperty("logging.structured.format.console")).isEqualTo("logstash");
    }

    @Test
    void defaultProfileKeepsPlainLogsWithTheRequestId() throws Exception {
        PropertySource<?> base = new YamlPropertySourceLoader()
                .load("base", new ClassPathResource("application.yml")).get(0);
        assertThat(base.getProperty("logging.structured.format.console")).isNull();
        assertThat((String) base.getProperty("logging.pattern.level")).contains("requestId");
    }
}
