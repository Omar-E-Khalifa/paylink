package com.uni.paylink.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of {@code biller_fields} (V2_7): an input a service requires from the customer
 * (US-07). {@code position} is the display/request order, starting at 1.
 */
@Entity
@Table(name = "biller_fields")
public class ServiceField {

    @Id
    private UUID id;

    @Column(name = "service_id", nullable = false, updatable = false)
    private UUID serviceId;

    @Column(nullable = false, columnDefinition = "text")
    private String name;

    @Column(nullable = false, columnDefinition = "text")
    private String label;

    @Column(nullable = false)
    private boolean required;

    @Column(columnDefinition = "text")
    private String pattern;

    @Column(nullable = false)
    private int position;

    /** JPA only. */
    protected ServiceField() {
    }

    public static ServiceField create(UUID serviceId, String name, String label, boolean required,
            String pattern, int position) {
        ServiceField field = new ServiceField();
        field.id = UUID.randomUUID();
        field.serviceId = Objects.requireNonNull(serviceId, "serviceId");
        field.name = Objects.requireNonNull(name, "name");
        field.label = Objects.requireNonNull(label, "label");
        field.required = required;
        field.pattern = pattern;
        field.position = position;
        return field;
    }

    public UUID getId() {
        return id;
    }

    public UUID getServiceId() {
        return serviceId;
    }

    public String getName() {
        return name;
    }

    public String getLabel() {
        return label;
    }

    public boolean isRequired() {
        return required;
    }

    public String getPattern() {
        return pattern;
    }

    public int getPosition() {
        return position;
    }
}
