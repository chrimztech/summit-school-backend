package com.brightminds.school.controller;

import com.brightminds.school.entity.*;
import com.brightminds.school.entity.enums.InvoiceStatus;
import com.brightminds.school.entity.enums.PaymentMethod;
import com.brightminds.school.entity.enums.PaymentStatus;
import com.brightminds.school.repository.*;
import com.brightminds.school.service.AuditService;
import com.brightminds.school.service.InvoiceBalanceService;
import com.brightminds.school.service.LencoService;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/fees")
@RequiredArgsConstructor
@Tag(name = "Fees & Payments")
@PreAuthorize("@perm.has('fees:view')")
public class FeeController {

    private final FeeItemRepository feeItemRepo;
    private final InvoiceRepository invoiceRepo;
    private final PaymentRepository paymentRepo;
    private final PupilRepository pupilRepo;
    private final TermRepository termRepo;
    private final AcademicYearRepository yearRepo;
    private final SchoolClassRepository classRepo;
    private final AuditService audit;
    private final InvoiceBalanceService invoiceBalanceService;
    private final GuardianPupilRepository gpRepo;
    private final GatewayTransactionRepository gatewayRepo;
    private final LencoService lencoService;

    // ─── Fee Items ────────────────────────────────────────────────────────────

    @GetMapping("/items")
    public List<FeeItem> listItems() { return feeItemRepo.findAll(); }

    @PreAuthorize("@perm.has('fees:configure')")
    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public FeeItem createItem(@RequestBody FeeItemRequest req) {
        FeeItem item = FeeItem.builder()
                .name(req.getName())
                .amount(req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO)
                .isRecurring(req.isRecurring())
                .dueDate(req.getDueDate())
                .build();
        item.setCategory(req.getCategory() != null ? req.getCategory() : "SCHOOL_FEE");
        if (req.getClassId() != null) classRepo.findById(req.getClassId()).ifPresent(item::setSchoolClass);
        if (req.getTermId() != null) termRepo.findById(req.getTermId()).ifPresent(item::setTerm);
        return feeItemRepo.save(item);
    }

    @PreAuthorize("@perm.has('fees:configure')")
    @PutMapping("/items/{id}")
    public FeeItem updateItem(@PathVariable UUID id, @RequestBody FeeItemRequest req) {
        FeeItem item = feeItemRepo.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Fee item not found"));
        if (req.getName() != null) item.setName(req.getName());
        if (req.getAmount() != null) item.setAmount(req.getAmount());
        if (req.getCategory() != null) item.setCategory(req.getCategory());
        if (req.getDueDate() != null) item.setDueDate(req.getDueDate());
        return feeItemRepo.save(item);
    }

    @PreAuthorize("@perm.has('fees:configure')")
    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteItem(@PathVariable UUID id) { feeItemRepo.deleteById(id); }

    // ─── Invoices ─────────────────────────────────────────────────────────────

    @GetMapping("/invoices")
    public List<Invoice> listInvoices(
            @RequestParam(required = false) UUID pupilId,
            @RequestParam(required = false) UUID termId,
            @RequestParam(required = false) UUID classId,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) UUID academicYearId) {
        List<Invoice> base;
        if (pupilId != null) base = invoiceRepo.findByPupilIdOrderByCreatedAtDesc(pupilId);
        else if (termId != null) base = invoiceRepo.findByTerm_IdOrderByCreatedAtDesc(termId);
        else base = invoiceRepo.findAllByOrderByCreatedAtDesc();
        base = filterByClassAndGrade(base, Invoice::getPupil, classId, grade);
        if (academicYearId != null) {
            base = base.stream()
                    .filter(i -> i.getTerm() != null && i.getTerm().getAcademicYear() != null
                            && academicYearId.equals(i.getTerm().getAcademicYear().getId()))
                    .toList();
        }
        return base;
    }

    // Display-only "balance brought forward" — the total still outstanding on invoices from
    // before the given year (undated/no-term invoices count as brought-forward too, since they
    // predate the year-scoping feature). Per product decision this is a computed summary line,
    // never a mutating opening-balance ledger entry, so it reads live off existing invoices.
    @GetMapping("/invoices/balance-brought-forward")
    public BigDecimal balanceBroughtForward(@RequestParam UUID academicYearId) {
        AcademicYear year = yearRepo.findById(academicYearId)
                .orElseThrow(() -> new EntityNotFoundException("Academic year not found"));
        return invoiceBalanceService.balanceBroughtForward(invoiceRepo.findAllByOrderByCreatedAtDesc(), year);
    }

    @GetMapping("/invoices/{id}")
    public Invoice getInvoice(@PathVariable UUID id) {
        return invoiceRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Invoice not found"));
    }

    // No way existed to remove an invoice at all (e.g. one created by mistake with no
    // payments against it) — it would sit permanently. Only allowed once every payment
    // against it has been reversed/removed first, both to avoid a FK violation (Payment.invoice
    // is not cascade-deleted) and to keep the audit trail intact for any invoice real money
    // actually touched.
    @PreAuthorize("@perm.has('fees:reverse')")
    @DeleteMapping("/invoices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteInvoice(@PathVariable UUID id) {
        Invoice invoice = invoiceRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Invoice not found"));
        if (!paymentRepo.findByInvoiceIdOrderByPaidOnDesc(id).isEmpty()) {
            throw new IllegalArgumentException("Cannot delete an invoice with payments recorded against it — reverse the payment(s) first.");
        }
        audit.log("DELETE_INVOICE", "Invoice", id.toString(),
                "invoiceNo " + invoice.getInvoiceNo() + ", total " + invoice.getTotal());
        invoiceRepo.deleteById(id);
    }

    @PreAuthorize("@perm.has('fees:create')")
    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    public Invoice createInvoice(@RequestBody InvoiceRequest req) {
        return saveInvoice(req);
    }

    @PreAuthorize("@perm.has('fees:create')")
    @PostMapping("/invoices/bulk")
    @ResponseStatus(HttpStatus.CREATED)
    public List<Invoice> bulkCreateInvoices(@RequestBody List<InvoiceRequest> reqs) {
        return reqs.stream().map(this::saveInvoice).toList();
    }

    // Runs daily at 01:00 — see also POST /fees/invoices/apply-late-fees for an on-demand trigger.
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 1 * * *")
    public void scheduledLateFees() { applyLateFees(); }

    @PreAuthorize("@perm.has('fees:create')")
    @PostMapping("/invoices/apply-late-fees")
    public List<Invoice> applyLateFees() {
        List<Invoice> overdue = invoiceRepo.findByDueDateBeforeAndStatusInAndLateFeeAppliedFalse(
                LocalDate.now(), List.of(InvoiceStatus.UNPAID, InvoiceStatus.PARTIAL));
        List<Invoice> created = new java.util.ArrayList<>();
        // Tagged with a shared LATE_FEE-category fee item (not left null) so these invoices
        // show up as their own bucket in Accounts instead of silently falling into School Fees.
        FeeItem lateFeeItem = feeItemRepo.findByCategoryAndNameAndTermIsNull("LATE_FEE", "Administrative Late Fee")
                .orElseGet(() -> feeItemRepo.save(FeeItem.builder()
                        .name("Administrative Late Fee")
                        .category("LATE_FEE")
                        .amount(LATE_FEE_AMOUNT)
                        .isRecurring(false)
                        .build()));
        for (Invoice original : overdue) {
            Invoice lateFee = Invoice.builder()
                    .invoiceNo(nextInvoiceNo())
                    .pupil(original.getPupil())
                    .term(original.getTerm())
                    .feeItem(lateFeeItem)
                    // Read the FeeItem's own (editable) amount rather than the hardcoded
                    // constant below — the constant only seeds the FeeItem the first time it's
                    // ever created. Using it here meant an admin editing "Administrative Late
                    // Fee" under Fee Items had no effect on future late fees whatsoever; they'd
                    // always come out at whatever LATE_FEE_AMOUNT happened to be in the jar.
                    .total(lateFeeItem.getAmount())
                    .description("Administrative late payment fee — overdue invoice " + original.getInvoiceNo())
                    .dueDate(LocalDate.now())
                    .build();
            created.add(invoiceRepo.save(lateFee));
            original.setLateFeeApplied(true);
            invoiceRepo.save(original);
        }
        return created;
    }

    // Only used to seed the "Administrative Late Fee" FeeItem the first time apply-late-fees
    // ever runs — after that, its actual amount (editable under Fees → Fee items) is what's
    // charged; see the .total(lateFeeItem.getAmount()) above.
    private static final BigDecimal LATE_FEE_AMOUNT = BigDecimal.valueOf(30);

    private String nextInvoiceNo() {
        return "INV-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase();
    }

    private Invoice saveInvoice(InvoiceRequest req) {
        Pupil pupil = pupilRepo.findById(req.getPupilId())
                .orElseThrow(() -> new EntityNotFoundException("Pupil not found: " + req.getPupilId()));
        String invNo = req.getInvoiceNo() != null && !req.getInvoiceNo().isBlank()
                ? req.getInvoiceNo()
                : nextInvoiceNo();
        Invoice inv = Invoice.builder()
                .invoiceNo(invNo)
                .pupil(pupil)
                .total(req.getTotal() != null ? req.getTotal() : BigDecimal.ZERO)
                .description(req.getDescription())
                .dueDate(req.getDueDate())
                .build();
        if (req.getTermId() != null) termRepo.findById(req.getTermId()).ifPresent(inv::setTerm);
        if (req.getFeeItemId() != null) feeItemRepo.findById(req.getFeeItemId()).ifPresent(inv::setFeeItem);
        return invoiceRepo.save(inv);
    }

    // ─── Payments ─────────────────────────────────────────────────────────────

    @GetMapping("/payments")
    public List<Payment> listPayments(
            @RequestParam(required = false) UUID pupilId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) UUID classId,
            @RequestParam(required = false) String grade,
            @RequestParam(required = false) UUID termId,
            @RequestParam(required = false) UUID academicYearId) {
        List<Payment> base;
        if (invoiceId != null) base = paymentRepo.findByInvoiceIdOrderByPaidOnDesc(invoiceId);
        else if (pupilId != null) base = paymentRepo.findByPupilIdOrderByPaidOnDesc(pupilId);
        else base = paymentRepo.findAllByOrderByPaidOnDesc();
        base = filterByClassAndGrade(base, Payment::getPupil, classId, grade);
        if (termId != null) {
            base = base.stream()
                    .filter(p -> p.getInvoice() != null && p.getInvoice().getTerm() != null
                            && termId.equals(p.getInvoice().getTerm().getId()))
                    .toList();
        }
        if (academicYearId != null) {
            base = base.stream()
                    .filter(p -> p.getInvoice() != null && p.getInvoice().getTerm() != null
                            && p.getInvoice().getTerm().getAcademicYear() != null
                            && academicYearId.equals(p.getInvoice().getTerm().getAcademicYear().getId()))
                    .toList();
        }
        return base;
    }

    @GetMapping("/payments/pending")
    public List<Payment> pendingPayments() {
        return paymentRepo.findByStatusOrderByCreatedAtDesc(PaymentStatus.PENDING);
    }

    @PreAuthorize("@perm.has('fees:collect')")
    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public Payment createPayment(@RequestBody PaymentRequest req) {
        Invoice invoice = null;
        Pupil pupil = null;

        if (req.getInvoiceId() != null) {
            invoice = invoiceRepo.findById(req.getInvoiceId())
                    .orElseThrow(() -> new EntityNotFoundException("Invoice not found"));
            pupil = invoice.getPupil();
        } else if (req.getPupilId() != null) {
            pupil = pupilRepo.findById(req.getPupilId())
                    .orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        }
        if (pupil == null) throw new IllegalArgumentException("Either invoiceId or pupilId is required");

        Payment payment = Payment.builder()
                .receiptNo(generateReceiptNo())
                .pupil(pupil)
                .invoice(invoice)
                .amount(req.getAmount())
                .method(req.getMethod() != null ? req.getMethod() : PaymentMethod.CASH)
                .paidOn(req.getPaidOn() != null ? req.getPaidOn() : LocalDate.now())
                .reference(req.getReference())
                .status(PaymentStatus.CONFIRMED)
                .build();
        if (invoice != null) invoiceBalanceService.adjust(invoice, payment.getAmount());
        return paymentRepo.save(payment);
    }

    // Correcting a wrongly-entered payment: if it had already been applied to an invoice's
    // paid total, the old amount is reversed and the new one re-applied so the invoice
    // balance stays accurate rather than drifting out of sync with the payment history.
    @PreAuthorize("@perm.has('fees:reverse')")
    @PutMapping("/payments/{id}")
    public Payment updatePayment(@PathVariable UUID id, @RequestBody PaymentRequest req) {
        Payment payment = paymentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Payment not found"));
        boolean wasConfirmed = payment.getStatus() == PaymentStatus.CONFIRMED;
        BigDecimal oldAmount = payment.getAmount();

        if (req.getAmount() != null) payment.setAmount(req.getAmount());
        if (req.getMethod() != null) payment.setMethod(req.getMethod());
        if (req.getPaidOn() != null) payment.setPaidOn(req.getPaidOn());
        if (req.getReference() != null) payment.setReference(req.getReference());

        if (wasConfirmed && payment.getInvoice() != null && req.getAmount() != null) {
            invoiceBalanceService.adjust(payment.getInvoice(), payment.getAmount().subtract(oldAmount));
        }
        audit.log("CORRECT_PAYMENT", "Payment", id.toString(),
                "amount " + oldAmount + " -> " + payment.getAmount() + " (receipt " + payment.getReceiptNo() + ")");
        return paymentRepo.save(payment);
    }

    @PreAuthorize("@perm.has('fees:reverse')")
    @DeleteMapping("/payments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePayment(@PathVariable UUID id) {
        Payment payment = paymentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Payment not found"));
        audit.log("DELETE_PAYMENT", "Payment", id.toString(),
                "amount " + payment.getAmount() + ", receipt " + payment.getReceiptNo()
                        + (payment.getPupil() != null ? ", pupil " + payment.getPupil().getFullName() : ""));
        if (payment.getStatus() == PaymentStatus.CONFIRMED && payment.getInvoice() != null) {
            invoiceBalanceService.adjust(payment.getInvoice(), payment.getAmount().negate());
        }
        paymentRepo.deleteById(id);
    }

    @PreAuthorize("@perm.has('fees:collect')")
    @PatchMapping("/payments/{id}/confirm")
    public Payment confirmPayment(@PathVariable UUID id) {
        Payment payment = paymentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Payment not found"));
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new IllegalArgumentException("Only pending payments can be confirmed");
        }
        if (payment.getInvoice() != null) invoiceBalanceService.adjust(payment.getInvoice(), payment.getAmount());
        payment.setStatus(PaymentStatus.CONFIRMED);
        return paymentRepo.save(payment);
    }

    @PreAuthorize("@perm.has('fees:collect')")
    @PatchMapping("/payments/{id}/reject")
    public Payment rejectPayment(@PathVariable UUID id, @RequestBody(required = false) RejectRequest req) {
        Payment payment = paymentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Payment not found"));
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new IllegalArgumentException("Only pending payments can be rejected");
        }
        payment.setStatus(PaymentStatus.REJECTED);
        payment.setRejectionReason(req != null ? req.getReason() : null);
        return paymentRepo.save(payment);
    }

    // Staff-initiated mobile money collection — e.g. a parent calls in and asks the office to
    // charge their phone. Unlike the parent-portal version there's no guardian-session ownership
    // check (staff already has fees:collect); the pupil's first linked guardian (preferring the
    // one flagged primary) is attached to the resulting transaction purely for record-keeping —
    // the phone number actually charged is whatever the caller types in, not necessarily theirs.
    @PreAuthorize("@perm.has('fees:collect')")
    @PostMapping("/invoices/{id}/pay-online")
    @ResponseStatus(HttpStatus.CREATED)
    public GatewayTransaction payOnline(@PathVariable UUID id, @RequestBody PayOnlineRequest req) {
        Invoice invoice = invoiceRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Invoice not found"));
        Guardian guardian = gpRepo.findByPupilId(invoice.getPupil().getId()).stream()
                .sorted((a, b) -> Boolean.compare(b.isPrimary(), a.isPrimary()))
                .map(GuardianPupil::getGuardian)
                .findFirst()
                .orElse(null);
        return lencoService.initiate(invoice, guardian, req.getAmount(), req.getPhone(), req.getOperator());
    }

    @PreAuthorize("@perm.has('fees:collect')")
    @GetMapping("/gateway-transactions/{reference}")
    public GatewayTransaction gatewayTransactionStatus(@PathVariable String reference) {
        return lencoService.checkStatus(reference);
    }

    // Grade groups every stream sharing a class name (e.g. "Grade 1 A" + "Grade 1 B"),
    // while classId narrows to one specific class/stream.
    private <T> List<T> filterByClassAndGrade(List<T> rows, java.util.function.Function<T, Pupil> pupilOf, UUID classId, String grade) {
        List<T> result = rows;
        if (classId != null) {
            result = result.stream()
                    .filter(r -> pupilOf.apply(r).getSchoolClass() != null
                            && classId.equals(pupilOf.apply(r).getSchoolClass().getId()))
                    .toList();
        }
        if (grade != null && !grade.isBlank()) {
            result = result.stream()
                    .filter(r -> pupilOf.apply(r).getSchoolClass() != null
                            && grade.equalsIgnoreCase(pupilOf.apply(r).getSchoolClass().getName()))
                    .toList();
        }
        return result;
    }

    private String generateReceiptNo() {
        return "RCT-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase();
    }

    // ─── DTOs ─────────────────────────────────────────────────────────────────

    @Data public static class FeeItemRequest {
        private String name;
        private BigDecimal amount;
        private UUID classId, termId;
        private boolean isRecurring = true;
        private String category = "SCHOOL_FEE";
        private LocalDate dueDate;
        // Explicit accessors: Jackson strips the "is" prefix from Lombok's isRecurring()/setRecurring()
        // by default, which would bind this as "recurring" instead of "isRecurring".
        @JsonProperty("isRecurring") public boolean isRecurring() { return isRecurring; }
        @JsonProperty("isRecurring") public void setRecurring(boolean isRecurring) { this.isRecurring = isRecurring; }
    }

    @Data public static class InvoiceRequest {
        private String invoiceNo;
        private UUID pupilId, termId, feeItemId;
        private BigDecimal total;
        private String description;
        private LocalDate dueDate;
    }

    @Data public static class PaymentRequest {
        private UUID pupilId, invoiceId;
        private BigDecimal amount;
        private PaymentMethod method;
        private LocalDate paidOn;
        private String reference;
    }

    @Data public static class RejectRequest {
        private String reason;
    }

    @Data public static class PayOnlineRequest {
        private BigDecimal amount;
        private String phone;
        private String operator;
    }
}
