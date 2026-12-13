/**
 * Cross-cutting platform services: the audit log, system settings and the event outbox.
 *
 * <p>These tables are owned by the platform, not by a feature module (ADR-0003). The platform
 * depends on no feature module; feature modules call its published {@code service} and
 * {@code dto} packages.
 */
package com.uni.paylink.platform;
