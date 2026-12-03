package com.mycom0216.checkout;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@Configuration
class CatalogSeed {
    @Bean
    @ConditionalOnProperty(name = "checkout.seed-catalog", havingValue = "true", matchIfMissing = true)
    ApplicationRunner seedCatalog(DataSource source) {
        return args -> new ResourceDatabasePopulator(new ClassPathResource("demo-catalog.sql")).execute(source);
    }
}
