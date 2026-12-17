package com.uni.paylink.catalog.service;

import com.uni.paylink.Money;
import com.uni.paylink.catalog.dto.BillerView;
import com.uni.paylink.catalog.dto.CatalogServiceView;
import com.uni.paylink.catalog.dto.CreateBillerRequest;
import com.uni.paylink.catalog.dto.CreateBillerServiceRequest;
import com.uni.paylink.catalog.dto.ServiceFieldRequest;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.dto.UpdateBillerRequest;
import com.uni.paylink.catalog.dto.UpdateBillerServiceRequest;
import com.uni.paylink.catalog.entity.Biller;
import com.uni.paylink.catalog.entity.BillerService;
import com.uni.paylink.catalog.entity.ServiceField;
import com.uni.paylink.catalog.exception.DuplicateCatalogEntryException;
import com.uni.paylink.catalog.exception.InvalidCatalogEntryException;
import com.uni.paylink.catalog.exception.UnknownBillerException;
import com.uni.paylink.catalog.exception.UnknownCatalogServiceException;
import com.uni.paylink.catalog.repository.BillerRepository;
import com.uni.paylink.catalog.repository.BillerServiceRepository;
import com.uni.paylink.catalog.repository.ServiceFieldRepository;
import com.uni.paylink.platform.service.AuditService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin side of the Biller Catalog (US-08): add, edit and disable billers and services without
 * a deployment. Every write validates the whole entry before saving and records an audit row
 * with the administrator as actor in the same transaction.
 */
@Service
public class CatalogAdminService {

    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");
    private static final Pattern FIELD_NAME = Pattern.compile("^[a-z][A-Za-z0-9]{0,49}$");

    private final BillerRepository billers;
    private final BillerServiceRepository services;
    private final ServiceFieldRepository fields;
    private final AuditService audit;
    private final Clock clock;

    public CatalogAdminService(BillerRepository billers, BillerServiceRepository services,
            ServiceFieldRepository fields, AuditService audit, Clock clock) {
        this.billers = Objects.requireNonNull(billers, "billers");
        this.services = Objects.requireNonNull(services, "services");
        this.fields = Objects.requireNonNull(fields, "fields");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional(readOnly = true)
    public List<BillerView> allBillers() {
        return billers.findAllByOrderByCodeAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public BillerView biller(UUID billerId) {
        return view(requireBiller(billerId));
    }

    @Transactional
    public BillerView createBiller(CreateBillerRequest request, UUID actorId) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(actorId, "actorId");
        String code = normalizeCode(request.code(), "Biller code");
        String name = normalizeName(request.name(), "Biller name");
        if (billers.existsByCode(code)) {
            throw new DuplicateCatalogEntryException("Biller code " + code + " already exists");
        }
        if (billers.existsByNameIgnoreCase(name)) {
            throw new DuplicateCatalogEntryException("Biller name " + name + " already exists");
        }

        List<PreparedService> preparedServices = new ArrayList<>();
        Set<String> serviceCodes = new HashSet<>();
        List<CreateBillerServiceRequest> requestedServices =
                request.services() == null ? List.of() : request.services();
        for (CreateBillerServiceRequest serviceRequest : requestedServices) {
            if (serviceRequest == null) {
                throw new InvalidCatalogEntryException("Service entry must not be null");
            }
            String serviceCode = normalizeCode(serviceRequest.code(), "Service code");
            if (!serviceCodes.add(serviceCode)) {
                throw new InvalidCatalogEntryException(
                        "Duplicate service code " + serviceCode + " in the same biller");
            }
            preparedServices.add(new PreparedService(serviceCode, serviceRequest.name(),
                    serviceRequest.minAmount(), serviceRequest.maxAmount(),
                    prepareFields(serviceRequest.fields())));
        }

        Instant now = Instant.now(clock);
        Biller biller = Biller.create(code, name, now);
        billers.saveAndFlush(biller);
        audit.record(actorId, "BILLER_CREATED", "BILLER", biller.getId().toString(),
                "Biller added by an administrator",
                details("code", biller.getCode(), "name", biller.getName(),
                        "services", preparedServices.size()));

        for (PreparedService prepared : preparedServices) {
            saveNewService(biller, prepared, actorId, now);
        }
        return view(biller);
    }

    @Transactional
    public BillerView updateBiller(UUID billerId, UpdateBillerRequest request, UUID actorId) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        String name = normalizeName(request.name(), "Biller name");
        if (billers.existsByNameIgnoreCaseAndIdNot(name, billerId)) {
            throw new DuplicateCatalogEntryException("Biller name " + name + " already exists");
        }
        String oldName = biller.getName();
        biller.rename(name);
        billers.saveAndFlush(biller);
        audit.record(actorId, "BILLER_UPDATED", "BILLER", billerId.toString(),
                "Biller edited by an administrator",
                details("code", biller.getCode(), "oldName", oldName, "newName", name));
        return view(biller);
    }

    @Transactional
    public BillerView disableBiller(UUID billerId, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        biller.disable();
        billers.saveAndFlush(biller);
        audit.record(actorId, "BILLER_DISABLED", "BILLER", billerId.toString(),
                "Biller disabled by an administrator",
                details("code", biller.getCode(), "name", biller.getName()));
        return view(biller);
    }

    @Transactional
    public BillerView enableBiller(UUID billerId, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        biller.enable();
        billers.saveAndFlush(biller);
        audit.record(actorId, "BILLER_ENABLED", "BILLER", billerId.toString(),
                "Biller enabled by an administrator",
                details("code", biller.getCode(), "name", biller.getName()));
        return view(biller);
    }

    @Transactional
    public CatalogServiceView createService(UUID billerId, CreateBillerServiceRequest request,
            UUID actorId) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        String code = normalizeCode(request.code(), "Service code");
        if (services.existsByBillerIdAndCode(billerId, code)) {
            throw new DuplicateCatalogEntryException(
                    "Service code " + code + " already exists for biller " + biller.getCode());
        }
        PreparedService prepared = new PreparedService(code, request.name(),
                request.minAmount(), request.maxAmount(), prepareFields(request.fields()));
        Instant now = Instant.now(clock);
        BillerService service = saveNewService(biller, prepared, actorId, now);
        return adminServiceView(biller, service);
    }

    @Transactional
    public CatalogServiceView updateService(UUID billerId, UUID serviceId,
            UpdateBillerServiceRequest request, UUID actorId) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        BillerService service = requireService(billerId, serviceId);
        String newName = normalizeName(request.name(), "Service name");
        BigDecimal newMin = requireRange(request.minAmount(), request.maxAmount());
        List<PreparedField> newFields = prepareFields(request.fields());

        String oldName = service.getName();
        String oldMin = service.getMinAmount().toPlainString();
        String oldMax = service.getMaxAmount().toPlainString();
        List<String> oldFieldNames = currentFields(serviceId).stream().map(ServiceField::getName)
                .toList();

        service.update(newName, request.minAmount(), request.maxAmount());
        services.saveAndFlush(service);
        List<ServiceField> existing = currentFields(serviceId);
        fields.deleteAll(existing);
        fields.flush();
        saveFields(serviceId, newFields);

        audit.record(actorId, "SERVICE_UPDATED", "BILLER_SERVICE", serviceId.toString(),
                "Service edited by an administrator",
                details("billerId", billerId.toString(), "code", service.getCode(),
                        "oldName", oldName, "newName", newName,
                        "oldMinAmount", oldMin, "newMinAmount", newMin.toPlainString(),
                        "oldMaxAmount", oldMax, "newMaxAmount", request.maxAmount().toPlainString(),
                        "oldFields", oldFieldNames,
                        "newFields", newFields.stream().map(PreparedField::name).toList()));
        return adminServiceView(biller, service);
    }

    @Transactional
    public CatalogServiceView disableService(UUID billerId, UUID serviceId, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        BillerService service = requireService(billerId, serviceId);
        service.disable();
        services.saveAndFlush(service);
        audit.record(actorId, "SERVICE_DISABLED", "BILLER_SERVICE", serviceId.toString(),
                "Service disabled by an administrator",
                details("billerId", billerId.toString(), "code", service.getCode(),
                        "name", service.getName()));
        return adminServiceView(biller, service);
    }

    @Transactional
    public CatalogServiceView enableService(UUID billerId, UUID serviceId, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        Biller biller = requireBiller(billerId);
        BillerService service = requireService(billerId, serviceId);
        service.enable();
        services.saveAndFlush(service);
        audit.record(actorId, "SERVICE_ENABLED", "BILLER_SERVICE", serviceId.toString(),
                "Service enabled by an administrator",
                details("billerId", billerId.toString(), "code", service.getCode(),
                        "name", service.getName()));
        return adminServiceView(biller, service);
    }

    private BillerService saveNewService(Biller biller, PreparedService prepared, UUID actorId,
            Instant now) {
        BillerService service = BillerService.create(biller.getId(), prepared.code(),
                prepared.name(), prepared.minAmount(), prepared.maxAmount(), now);
        services.saveAndFlush(service);
        saveFields(service.getId(), prepared.fields());
        audit.record(actorId, "SERVICE_CREATED", "BILLER_SERVICE", service.getId().toString(),
                "Service added by an administrator",
                details("billerId", biller.getId().toString(), "code", service.getCode(),
                        "name", service.getName(),
                        "minAmount", service.getMinAmount().toPlainString(),
                        "maxAmount", service.getMaxAmount().toPlainString(),
                        "fields", prepared.fields().stream().map(PreparedField::name).toList()));
        return service;
    }

    private void saveFields(UUID serviceId, List<PreparedField> preparedFields) {
        List<ServiceField> rows = new ArrayList<>();
        int position = 1;
        for (PreparedField field : preparedFields) {
            rows.add(ServiceField.create(serviceId, field.name(), field.label(), field.required(),
                    field.pattern(), position++));
        }
        fields.saveAllAndFlush(rows);
    }

    private List<ServiceField> currentFields(UUID serviceId) {
        return fields.findByServiceIdOrderByPositionAscNameAsc(serviceId);
    }

    private BillerView view(Biller biller) {
        List<CatalogServiceView> serviceViews =
                services.findByBillerIdOrderByCodeAsc(biller.getId()).stream()
                        .map(service -> adminServiceView(biller, service))
                        .toList();
        return new BillerView(biller.getId(), biller.getCode(), biller.getName(),
                biller.isActive(), biller.getCreatedAt(), serviceViews);
    }

    private CatalogServiceView adminServiceView(Biller biller, BillerService service) {
        List<ServiceFieldView> fieldViews = CatalogViews.fields(currentFields(service.getId()));
        return new CatalogServiceView(
                service.getId(),
                biller.getId(),
                biller.getCode(),
                biller.getName(),
                service.getCode(),
                service.getName(),
                new Money(service.getMinAmount()),
                new Money(service.getMaxAmount()),
                service.isActive(),
                fieldViews);
    }

    private Biller requireBiller(UUID billerId) {
        Objects.requireNonNull(billerId, "billerId");
        return billers.findById(billerId)
                .orElseThrow(() -> new UnknownBillerException("Biller " + billerId + " was not found"));
    }

    private BillerService requireService(UUID billerId, UUID serviceId) {
        Objects.requireNonNull(serviceId, "serviceId");
        return services.findByIdAndBillerId(serviceId, billerId)
                .orElseThrow(() -> new UnknownCatalogServiceException(
                        "Service " + serviceId + " was not found for biller " + billerId));
    }

    private static List<PreparedField> prepareFields(List<ServiceFieldRequest> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new InvalidCatalogEntryException("A service must define at least one field");
        }
        List<PreparedField> prepared = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (ServiceFieldRequest field : requested) {
            if (field == null) {
                throw new InvalidCatalogEntryException("Field entry must not be null");
            }
            String name = field.name() == null ? "" : field.name().trim();
            if (!FIELD_NAME.matcher(name).matches()) {
                throw new InvalidCatalogEntryException(
                        "Field name must match " + FIELD_NAME.pattern() + ": " + field.name());
            }
            if (!names.add(name)) {
                throw new InvalidCatalogEntryException("Duplicate field name " + name);
            }
            String label = normalizeName(field.label(), "Field label");
            String pattern = field.pattern() == null || field.pattern().isBlank()
                    ? null : field.pattern().trim();
            if (pattern != null) {
                try {
                    Pattern.compile(pattern);
                } catch (PatternSyntaxException invalid) {
                    throw new InvalidCatalogEntryException(
                            "Field " + name + " pattern is not a valid regular expression");
                }
            }
            prepared.add(new PreparedField(name, label, field.required(), pattern));
        }
        return prepared;
    }

    private static BigDecimal requireRange(BigDecimal minAmount, BigDecimal maxAmount) {
        if (minAmount == null || minAmount.signum() <= 0) {
            throw new InvalidCatalogEntryException("minAmount must be greater than 0");
        }
        if (maxAmount == null) {
            throw new InvalidCatalogEntryException("maxAmount is required");
        }
        if (maxAmount.compareTo(minAmount) < 0) {
            throw new InvalidCatalogEntryException(
                    "maxAmount must be greater than or equal to minAmount");
        }
        return minAmount;
    }

    private static String normalizeCode(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidCatalogEntryException(label + " is required");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new InvalidCatalogEntryException(
                    label + " must match " + CODE.pattern() + ": " + raw);
        }
        return code;
    }

    private static String normalizeName(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidCatalogEntryException(label + " is required");
        }
        return raw.trim();
    }

    private static Map<String, Object> details(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private record PreparedField(String name, String label, boolean required, String pattern) {
    }

    private record PreparedService(String code, String name, BigDecimal minAmount,
            BigDecimal maxAmount, List<PreparedField> fields) {

        private PreparedService {
            name = normalizeName(name, "Service name");
            requireRange(minAmount, maxAmount);
            if (fields == null || fields.isEmpty()) {
                throw new InvalidCatalogEntryException("A service must define at least one field");
            }
            fields = List.copyOf(fields);
        }
    }
}
