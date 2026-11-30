package com.example.orders.authz;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;

@Configuration(proxyBeanMethods = false)
class AuthzShowcaseConfig {

    // Turns on {placeholder} templates in meta-annotations such as @RequiresPermission("orders:delete").
    // Declare it static so it is registered before the method-security infrastructure reads it.
    @Bean
    static AnnotationTemplateExpressionDefaults templateExpressionDefaults() {
        return new AnnotationTemplateExpressionDefaults();
    }
}
