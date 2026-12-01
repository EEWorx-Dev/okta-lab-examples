package com.example.orders.authz;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Step 07: a parameterised authorization annotation, {@code @RequiresPermission("orders:delete")}.
 *
 * <p>Templated meta-annotation: {@code {value}} is replaced with the annotation's value before the SpEL is
 * parsed, so the check becomes {@code hasAuthority('PERM_orders:delete')}. On by default in Spring Security 7;
 * on 6.3 to 6.5 it needs an {@code AnnotationTemplateExpressionDefaults} bean (see {@link AuthzConfig}), and
 * without that bean the placeholder stays as-is and the check always fails (403).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('PERM_{value}')")
public @interface RequiresPermission {
    /** Permission name as it appears in the token's {@code permissions} claim, e.g. {@code orders:delete}. */
    String value();
}
