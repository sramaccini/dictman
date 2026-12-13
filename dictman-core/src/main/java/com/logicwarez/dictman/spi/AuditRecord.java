package com.logicwarez.dictman.spi;

import java.time.Instant;
import java.util.Map;

/**
 * One line of the audit log.
 *
 * @param objectKind {@code dictionary}, {@code entry}, {@code mapping} or {@code mapping_entry}
 * @param objectCode e.g. {@code order.status} or {@code order.status/A1}
 * @param action     {@code create}, {@code update}, {@code delete} or {@code import}
 * @param detail     values written (JSON in the database)
 */
public record AuditRecord(Instant at, String actor, String tenant, String objectKind, String objectCode,
                          String action, Map<String, Object> detail) {
}
