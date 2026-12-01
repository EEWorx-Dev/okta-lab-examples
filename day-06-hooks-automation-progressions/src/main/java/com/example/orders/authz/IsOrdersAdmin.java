package com.example.orders.authz;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Step 07: a plain meta-annotation (no template, no extra bean): one readable name for a rule you would
 * otherwise copy-paste. The token must carry the orders:read scope AND the user the "admin" permission (FC Admins).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('SCOPE_orders:read') and hasAuthority('PERM_admin')")
public @interface IsOrdersAdmin {
}
