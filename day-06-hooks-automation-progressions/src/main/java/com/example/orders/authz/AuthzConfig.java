package com.example.orders.authz;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.annotation.AnnotationTemplateExpressionDefaults;

/**
 * Step 07: {placeholder} templates in security meta-annotations such as @RequiresPermission("orders:delete").
 *
 * <p>Spring Security 7 resolves templates by default, so on this project the bean is optional. It is REQUIRED on
 * Spring Security 6.3 to 6.5: without it the placeholder is left in the SpEL as-is and every call gets 403.
 * Keeping it makes the code work on both, and it is the place to customise template handling.
 *
 * <p>A typo in a placeholder (e.g. {valu}) is not reported: the check just fails with 403. Test your annotations.
 */
@Configuration(proxyBeanMethods = false)
class AuthzConfig {

    // static: registered before the method-security infrastructure (itself built very early) looks for it.
    @Bean
    static AnnotationTemplateExpressionDefaults templateExpressionDefaults() {
        return new AnnotationTemplateExpressionDefaults();
    }
}
