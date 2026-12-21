package com.maraberto.audit.api;

/**
 * Ações registradas na trilha (ADR-027).
 *
 * <p>São strings estáveis, não um enum: um módulo novo pode registrar a sua
 * ação sem alterar o contrato do módulo {@code audit}. O valor fica gravado na
 * coluna {@code action} e é o filtro da tela de auditoria.
 */
public final class AuditActions {

    public static final String USER_CREATED = "USER_CREATED";
    public static final String USER_ACTIVATED = "USER_ACTIVATED";
    public static final String USER_DEACTIVATED = "USER_DEACTIVATED";
    public static final String USER_ROLE_CHANGED = "USER_ROLE_CHANGED";
    public static final String USER_SCOPE_UPDATED = "USER_SCOPE_UPDATED";
    public static final String USER_PASSWORD_RESET = "USER_PASSWORD_RESET";
    public static final String PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String PASSWORD_RESET_REQUESTED = "PASSWORD_RESET_REQUESTED";
    public static final String PASSWORD_RESET_COMPLETED = "PASSWORD_RESET_COMPLETED";
    public static final String MFA_ENABLED = "MFA_ENABLED";
    public static final String MFA_DISABLED = "MFA_DISABLED";
    public static final String MFA_RECOVERY_REGENERATED = "MFA_RECOVERY_REGENERATED";
    public static final String MFA_ADMIN_RESET = "MFA_ADMIN_RESET";
    public static final String MFA_TRUSTED_DEVICE_ADDED = "MFA_TRUSTED_DEVICE_ADDED";
    public static final String MFA_TRUSTED_DEVICES_REVOKED = "MFA_TRUSTED_DEVICES_REVOKED";
    public static final String MFA_RECOVERY_EMAIL_REQUESTED = "MFA_RECOVERY_EMAIL_REQUESTED";
    public static final String MFA_EMAIL_RECOVERED = "MFA_EMAIL_RECOVERED";
    public static final String STATION_ACTIVATED = "STATION_ACTIVATED";
    public static final String STATION_DEACTIVATED = "STATION_DEACTIVATED";
    public static final String STATION_REPOSITIONED = "STATION_REPOSITIONED";
    public static final String SHIFT_CLOSED_IDLE = "SHIFT_CLOSED_IDLE";
    public static final String IMPORT_APPLIED = "IMPORT_APPLIED";
    public static final String UNMAPPED_SIGNAL_DECIDED = "UNMAPPED_SIGNAL_DECIDED";
    public static final String OCCURRENCE_CREATED = "OCCURRENCE_CREATED";
    public static final String OCCURRENCE_CLOSED = "OCCURRENCE_CLOSED";
    public static final String OCCURRENCE_EDITED = "OCCURRENCE_EDITED";
    public static final String PERSON_REVEALED = "PERSON_REVEALED";
    public static final String CONTENT_CREATED = "CONTENT_CREATED";
    public static final String CONTENT_UPDATED = "CONTENT_UPDATED";
    public static final String CONTENT_PUBLISHED = "CONTENT_PUBLISHED";
    public static final String CONTENT_UNPUBLISHED = "CONTENT_UNPUBLISHED";
    public static final String CONTENT_REORDERED = "CONTENT_REORDERED";
    public static final String CONTENT_DELETED = "CONTENT_DELETED";
    public static final String RISK_ZONE_CREATED = "RISK_ZONE_CREATED";
    public static final String RISK_ZONE_UPDATED = "RISK_ZONE_UPDATED";
    public static final String RISK_ZONE_STATUS_CHANGED = "RISK_ZONE_STATUS_CHANGED";
    public static final String RISK_ZONE_CONFIRMED = "RISK_ZONE_CONFIRMED";
    public static final String RISK_ZONE_DELETED = "RISK_ZONE_DELETED";
    public static final String ANALYTICS_REPORT_REQUESTED = "ANALYTICS_REPORT_REQUESTED";
    public static final String ANALYTICS_REPORT_GENERATED = "ANALYTICS_REPORT_GENERATED";
    public static final String ANALYTICS_REPORT_FAILED = "ANALYTICS_REPORT_FAILED";
    public static final String ANALYTICS_REPORT_DOWNLOADED = "ANALYTICS_REPORT_DOWNLOADED";
    public static final String ANALYTICS_REPORT_EXPIRED = "ANALYTICS_REPORT_EXPIRED";

    private AuditActions() {
    }
}
