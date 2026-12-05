package com.mycom0216.checkout;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

// 스키마 초기화 후에만 예시 상품을 넣는다. 운영 모드에서는 이 시드가 꺼져 있어야 한다.
@Configuration
class CatalogSeed {
    @Bean
    @ConditionalOnProperty(name = "checkout.seed-catalog", havingValue = "true", matchIfMissing = true)
    ApplicationRunner seedCatalog(DataSource source) {
        return args -> new ResourceDatabasePopulator(new ClassPathResource("demo-catalog.sql")).execute(source);
    }
}
