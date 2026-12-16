package com.uni.paylink.catalog.repository;

import com.uni.paylink.Money;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.service.BillerCatalog;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads {@code billers}, {@code biller_services} and {@code biller_fields} (V2_7) for
 * {@link BillerCatalog}. Plain JDBC, so it does not get in the way of the catalog's own JPA
 * entities when the admin CRUD (US-08) adds them; that work may replace this class.
 *
 * <p>The {@link JdbcTemplate} is resolved lazily because some Spring test slices exclude the
 * data-source auto-configuration and only load the web/security layer.
 */
@Repository
public class JdbcBillerCatalog implements BillerCatalog {

    private final ObjectProvider<JdbcTemplate> jdbc;

    public JdbcBillerCatalog(ObjectProvider<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BillerServiceView> findService(UUID serviceId) {
        JdbcTemplate template = jdbc.getObject();
        List<ServiceFieldView> fields = template.query(
                "SELECT name, label, required, pattern FROM biller_fields"
                        + " WHERE service_id = ? ORDER BY position, name",
                (rs, n) -> new ServiceFieldView(rs.getString("name"), rs.getString("label"),
                        rs.getBoolean("required"), rs.getString("pattern")),
                serviceId);
        return template.query(
                "SELECT b.id AS biller_id, b.code AS biller_code, b.name AS biller_name, b.active AS biller_active,"
                        + " s.id AS service_id, s.code AS service_code, s.name AS service_name,"
                        + " s.min_amount, s.max_amount, s.active AS service_active"
                        + " FROM biller_services s JOIN billers b ON b.id = s.biller_id WHERE s.id = ?",
                (rs, n) -> new BillerServiceView(rs.getObject("biller_id", UUID.class),
                        rs.getString("biller_code"), rs.getString("biller_name"),
                        rs.getObject("service_id", UUID.class), rs.getString("service_code"),
                        rs.getString("service_name"), new Money(rs.getBigDecimal("min_amount")),
                        new Money(rs.getBigDecimal("max_amount")),
                        rs.getBoolean("biller_active") && rs.getBoolean("service_active"), fields),
                serviceId).stream().findFirst();
    }
}
