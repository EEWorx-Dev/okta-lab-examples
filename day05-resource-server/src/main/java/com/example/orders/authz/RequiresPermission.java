package com.example.orders.authz;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Custom, parameterised authorization annotation: {@code @RequiresPermission("orders:delete")}.
 *
 * <p>Spring Security 6.3+ "templated meta-annotations": {@code {value}} below is replaced with the
 * annotation's value before the SpEL is parsed, so the check becomes
 * {@code hasAuthority('PERM_orders:delete')}. This needs ONE bean:
 * {@code AnnotationTemplateExpressionDefaults} (see {@link AuthzShowcaseConfig}).
 * Without that bean the placeholder is not replaced and the check always fails.
 *
 * <p>PERM_* authorities come from the Okta access-token claim {@code permissions}
 * (group attribute), mapped in {@code OrdersApiApplication.jwtConverter()}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('PERM_{value}')")
public @interface RequiresPermission {
    /** Permission name as it appears in the token's {@code permissions} claim, e.g. {@code orders:delete}. */
    String value();
}
