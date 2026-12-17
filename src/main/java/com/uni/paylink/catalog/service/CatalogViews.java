package com.uni.paylink.catalog.service;

import com.uni.paylink.Money;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.entity.Biller;
import com.uni.paylink.catalog.entity.BillerService;
import com.uni.paylink.catalog.entity.ServiceField;
import java.util.List;

/** Shared mapping from catalog entities to published DTOs, kept out of controllers. */
final class CatalogViews {

    private CatalogViews() {
    }

    static List<ServiceFieldView> fields(List<ServiceField> fields) {
        return fields.stream()
                .map(field -> new ServiceFieldView(field.getName(), field.getLabel(),
                        field.isRequired(), field.getPattern()))
                .toList();
    }

    static BillerServiceView activeService(Biller biller, BillerService service,
            List<ServiceField> fields) {
        return new BillerServiceView(
                biller.getId(),
                biller.getCode(),
                biller.getName(),
                service.getId(),
                service.getCode(),
                service.getName(),
                new Money(service.getMinAmount()),
                new Money(service.getMaxAmount()),
                true,
                fields(fields));
    }
}
