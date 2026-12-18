package com.brightminds.school.controller;

import com.brightminds.school.entity.AcademicYear;
import com.brightminds.school.entity.enums.LoanStatus;
import com.brightminds.school.entity.enums.PaymentStatus;
import com.brightminds.school.repository.*;
import com.brightminds.school.service.PupilService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/reports")
@RequiredArgsConstructor
@Tag(name = "Reports")
@PreAuthorize("@perm.has('reports:view')")
public class ReportController {

    private final PupilRepository pupils;
    private final PupilService pupilService;
    private final StaffRepository staff;
    private final SchoolClassRepository classes;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final ExpenseRepository expenses;
    private final LibraryBookRepository libraryBooks;
    private final LibraryLoanRepository libraryLoans;
    private final AttendanceRepository attendance;
    private final AdmissionRepository admissions;
    private final VehicleRepository vehicles;
    private final HealthRecordRepository healthRecords;
    private final AcademicYearRepository years;

    // Counts/sums below the staff/classes/library/vehicle lines are events that happened on a
    // date, so an academicYearId narrows each to that year's start/end window; staff, classes,
    // library catalog, active loans and vehicles are permanent records with no "year" of their
    // own and are always reported as of today regardless of which year is selected.
    @GetMapping("/summary")
    public ReportSummary summary(@RequestParam(required = false) UUID academicYearId) {
        AcademicYear year = academicYearId != null
                ? years.findById(academicYearId).orElseThrow(() -> new EntityNotFoundException("Academic year not found"))
                : null;
        ReportSummary r = new ReportSummary();
        r.setTotalPupils(year != null ? pupilService.getAllForYear(year.getId()).size() : pupils.count());
        r.setTotalStaff(staff.count());
        r.setTotalClasses(classes.count());
        r.setFeesCollected(payments.findAll().stream()
                .filter(p -> p.getStatus() == PaymentStatus.CONFIRMED)
                .filter(p -> inYear(p.getPaidOn(), year))
                .map(p -> p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue());
        r.setFeesBilled(invoices.findAll().stream()
                .filter(i -> inYear(i.getDueDate(), year))
                .map(i -> i.getTotal() != null ? i.getTotal() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue());
        r.setTotalExpenses(expenses.findAll().stream()
                .filter(e -> inYear(e.getSpentOn(), year))
                .map(e -> e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue());
        r.setLibraryBooks(libraryBooks.count());
        r.setActiveLoans(libraryLoans.findByStatus(LoanStatus.BORROWED).size());
        r.setAttendancePresent(attendance.findAll().stream().filter(a -> inYear(a.getDate(), year)).count());
        r.setTotalAdmissions(admissions.findAll().stream()
                .filter(a -> year == null || (a.getCreatedAt() != null
                        && inYear(a.getCreatedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate(), year)))
                .count());
        r.setTotalVehicles(vehicles.count());
        r.setClinicVisits(healthRecords.findAll().stream().filter(h -> inYear(h.getVisitDate(), year)).count());
        return r;
    }

    private boolean inYear(LocalDate date, AcademicYear year) {
        if (year == null) return true;
        return date != null && !date.isBefore(year.getStartDate()) && !date.isAfter(year.getEndDate());
    }

    @Data
    public static class ReportSummary {
        private long totalPupils, totalStaff, totalClasses, libraryBooks, activeLoans,
                attendancePresent, totalAdmissions, totalVehicles, clinicVisits;
        private double feesCollected, feesBilled, totalExpenses;
    }
}
