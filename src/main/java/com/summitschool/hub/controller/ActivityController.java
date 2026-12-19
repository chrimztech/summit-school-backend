package com.summitschool.hub.controller;

import com.summitschool.hub.entity.*;
import com.summitschool.hub.entity.enums.InvoiceStatus;
import com.summitschool.hub.entity.enums.PupilStatus;
import com.summitschool.hub.repository.*;
import com.summitschool.hub.service.AuditService;
import com.summitschool.hub.service.ClassScopeService;
import com.summitschool.hub.service.FeeAutoBillingService;
import com.summitschool.hub.service.ParentPortalService;
import com.summitschool.hub.service.PermissionService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Activities & Clubs. Responses are compact maps rather than entities: an Activity's teacher is
 * a Staff row (salary, bank details) and enrolments carry full Pupil rows, neither of which
 * every viewer of a club roster should receive.
 *
 * Access: activities:view to see; activities:manage to run everything; the teacher in charge
 * of an activity may additionally manage that activity's roster, register and achievements.
 */
@RestController
@RequestMapping("/activities")
@RequiredArgsConstructor
@Tag(name = "Activities & Clubs")
public class ActivityController {

    static final Set<String> CATEGORIES = Set.of("SPORT", "CLUB", "ARTS", "ACADEMIC", "FACILITY", "OTHER");
    static final Set<String> LEVELS = Set.of("SCHOOL", "ZONE", "DISTRICT", "PROVINCIAL", "NATIONAL", "INTERNATIONAL");
    static final Set<String> ATTENDANCE = Set.of("PRESENT", "ABSENT", "EXCUSED");
    static final Set<String> DAYS = Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private final ActivityRepository activityRepo;
    private final ActivityEnrollmentRepository enrollmentRepo;
    private final ActivitySessionRepository sessionRepo;
    private final ActivityAttendanceRepository attendanceRepo;
    private final ActivityAchievementRepository achievementRepo;
    private final StaffRepository staffRepo;
    private final SchoolClassRepository classRepo;
    private final PupilRepository pupilRepo;
    private final TermRepository termRepo;
    private final InvoiceRepository invoiceRepo;
    private final FeeItemRepository feeItemRepo;
    private final AppUserRepository userRepo;
    private final PermissionService perm;
    private final ClassScopeService scopeService;
    private final FeeAutoBillingService billing;
    private final ParentPortalService parentPortal;
    private final AuditService audit;

    // ───────────────────────────── Catalogue ─────────────────────────────

    @GetMapping
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(@RequestParam(required = false) Boolean active, Authentication auth) {
        UUID me = currentUserId(auth);
        return activityRepo.findAllByOrderByNameAsc().stream()
                .filter(a -> active == null || a.isActive() == active)
                .map(a -> activityDto(a, me))
                .toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public Map<String, Object> get(@PathVariable UUID id, Authentication auth) {
        Activity a = activity(id);
        Map<String, Object> out = activityDto(a, currentUserId(auth));
        out.put("enrollments", enrollmentRepo.findByActivityIdOrderByStartDateDesc(id).stream()
                .sorted(Comparator.comparing((ActivityEnrollment e) -> !ActivityEnrollment.ACTIVE.equals(e.getStatus()))
                        .thenComparing(e -> e.getPupil().getFullName(), String.CASE_INSENSITIVE_ORDER))
                .map(this::enrollmentDto).toList());
        return out;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> create(@RequestBody ActivityReq req, Authentication auth) {
        if (activityRepo.existsByNameIgnoreCase(trim(req.getName()))) {
            throw new IllegalArgumentException("An activity with that name already exists");
        }
        Activity a = new Activity();
        apply(a, req);
        a = activityRepo.save(a);
        audit.log("CREATE_ACTIVITY", "Activity", a.getId().toString(), a.getName());
        return activityDto(a, currentUserId(auth));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> update(@PathVariable UUID id, @RequestBody ActivityReq req, Authentication auth) {
        Activity a = activity(id);
        String oldName = a.getName();
        BigDecimal oldFee = a.getFee();
        if (activityRepo.existsByNameIgnoreCaseAndIdNot(trim(req.getName()), id)) {
            throw new IllegalArgumentException("An activity with that name already exists");
        }
        apply(a, req);
        // Keep this term's ACTIVITY fee item in step, so pupils enrolled from now on are billed
        // the new name/amount; invoices already raised are left exactly as issued.
        if (!Objects.equals(oldName, a.getName()) || !sameAmount(oldFee, a.getFee())) {
            termRepo.findByIsCurrentTrue()
                    .flatMap(t -> feeItemRepo.findByCategoryAndNameAndTerm_Id("ACTIVITY", oldName, t.getId()))
                    .ifPresent(fi -> {
                        fi.setName(a.getName());
                        if (a.getFee() != null) fi.setAmount(a.getFee());
                        feeItemRepo.save(fi);
                    });
        }
        activityRepo.save(a);
        audit.log("UPDATE_ACTIVITY", "Activity", id.toString(), a.getName());
        return activityDto(a, currentUserId(auth));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@perm.has('activities:manage')")
    @Transactional
    public void delete(@PathVariable UUID id) {
        Activity a = activity(id);
        if (!enrollmentRepo.findByActivityIdOrderByStartDateDesc(id).isEmpty()) {
            throw new IllegalArgumentException(
                    "This activity has enrolment history. Mark it inactive instead, so pupils' records are kept.");
        }
        activityRepo.delete(a);
        audit.log("DELETE_ACTIVITY", "Activity", id.toString(), a.getName());
    }

    // ───────────────────────────── Enrolment ─────────────────────────────

    /** Pupils who could join (active, in an eligible class, not already enrolled). */
    @GetMapping("/{id}/eligible-pupils")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> eligiblePupils(@PathVariable UUID id, Authentication auth) {
        Activity a = activity(id);
        assertCanManage(a, auth);
        Set<UUID> enrolled = enrollmentRepo.findByActivityIdAndStatus(id, ActivityEnrollment.ACTIVE).stream()
                .map(e -> e.getPupil().getId()).collect(Collectors.toSet());
        Set<UUID> classes = a.getEligibleClasses().stream().map(SchoolClass::getId).collect(Collectors.toSet());
        return pupilRepo.findByStatus(PupilStatus.ACTIVE).stream()
                .filter(p -> !enrolled.contains(p.getId()))
                .filter(p -> classes.isEmpty() || (p.getSchoolClass() != null && classes.contains(p.getSchoolClass().getId())))
                .sorted(Comparator.comparing(Pupil::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(this::pupilBrief).toList();
    }

    @PostMapping("/{id}/enrollments")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> enroll(@PathVariable UUID id, @RequestBody EnrollReq req, Authentication auth) {
        Activity a = activity(id);
        assertCanManage(a, auth);
        if (!a.isActive()) throw new IllegalArgumentException("This activity is inactive. Reactivate it before enrolling pupils.");
        if (req.getPupilIds() == null || req.getPupilIds().isEmpty()) throw new IllegalArgumentException("Choose at least one pupil");

        Set<UUID> classes = a.getEligibleClasses().stream().map(SchoolClass::getId).collect(Collectors.toSet());
        long active = enrollmentRepo.countByActivityIdAndStatus(id, ActivityEnrollment.ACTIVE);
        List<Map<String, Object>> enrolled = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        BigDecimal billed = BigDecimal.ZERO;

        for (UUID pupilId : new LinkedHashSet<>(req.getPupilIds())) {
            Pupil p = pupilRepo.findById(pupilId).orElse(null);
            String reason = null;
            if (p == null) reason = "Pupil not found";
            else if (p.getStatus() != PupilStatus.ACTIVE) reason = "Pupil is not active";
            else if (!classes.isEmpty() && (p.getSchoolClass() == null || !classes.contains(p.getSchoolClass().getId())))
                reason = "Pupil's class is not eligible for this activity";
            else if (enrollmentRepo.findByActivityIdAndPupilIdAndStatus(id, pupilId, ActivityEnrollment.ACTIVE).isPresent())
                reason = "Already enrolled";
            else if (a.getCapacity() != null && active >= a.getCapacity())
                reason = "Activity is full (capacity " + a.getCapacity() + ")";
            if (reason != null) {
                skipped.add(Map.of("pupilId", pupilId, "name", p != null ? p.getFullName() : "Unknown", "reason", reason));
                continue;
            }
            ActivityEnrollment e = ActivityEnrollment.builder()
                    .activity(a).pupil(p)
                    .role(StringUtils.hasText(req.getRole()) ? req.getRole().trim() : "Member")
                    .startDate(req.getStartDate() != null ? req.getStartDate() : LocalDate.now())
                    .notes(blankToNull(req.getNotes()))
                    .build();
            if (req.isBill()) {
                Invoice inv = billing.billActivityFee(a, p);
                if (inv != null) { e.setInvoice(inv); billed = billed.add(inv.getTotal()); }
            }
            e = enrollmentRepo.save(e);
            active++;
            enrolled.add(enrollmentDto(e));
            audit.log("ENROL_ACTIVITY", "ActivityEnrollment", e.getId().toString(), a.getName() + " — " + p.getFullName());
        }
        return Map.of("enrolled", enrolled, "skipped", skipped, "amountBilled", billed);
    }

    @PatchMapping("/enrollments/{enrollmentId}")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> updateEnrollment(@PathVariable UUID enrollmentId, @RequestBody EnrollmentUpdateReq req, Authentication auth) {
        ActivityEnrollment e = enrollment(enrollmentId);
        assertCanManage(e.getActivity(), auth);
        if (StringUtils.hasText(req.getRole())) e.setRole(req.getRole().trim());
        if (req.getNotes() != null) e.setNotes(blankToNull(req.getNotes()));
        return enrollmentDto(enrollmentRepo.save(e));
    }

    @PostMapping("/enrollments/{enrollmentId}/withdraw")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> withdraw(@PathVariable UUID enrollmentId, @RequestBody(required = false) WithdrawReq req, Authentication auth) {
        ActivityEnrollment e = enrollment(enrollmentId);
        assertCanManage(e.getActivity(), auth);
        if (!ActivityEnrollment.ACTIVE.equals(e.getStatus())) throw new IllegalArgumentException("This pupil has already left the activity");
        WithdrawReq r = req != null ? req : new WithdrawReq();
        e.setStatus(ActivityEnrollment.WITHDRAWN);
        e.setEndDate(r.getEndDate() != null ? r.getEndDate() : LocalDate.now());
        boolean invoiceRemoved = false;
        // An untouched activity-fee invoice is removed (as Fees does for an invoice without
        // payments). Anything already paid is left for the bursar to refund or credit.
        Invoice inv = e.getInvoice();
        if (r.isRemoveUnpaidInvoice() && inv != null && inv.getStatus() == InvoiceStatus.UNPAID
                && (inv.getPaid() == null || inv.getPaid().signum() == 0)) {
            e.setInvoice(null);
            enrollmentRepo.save(e);
            invoiceRepo.delete(inv);
            invoiceRemoved = true;
            audit.log("DELETE_INVOICE", "Invoice", inv.getId().toString(), "Unpaid activity fee removed on withdrawal: " + inv.getInvoiceNo());
        } else {
            enrollmentRepo.save(e);
        }
        audit.log("WITHDRAW_ACTIVITY", "ActivityEnrollment", e.getId().toString(),
                e.getActivity().getName() + " — " + e.getPupil().getFullName());
        Map<String, Object> out = enrollmentDto(e);
        out.put("invoiceRemoved", invoiceRemoved);
        return out;
    }

    // ───────────────────────────── Register ─────────────────────────────

    @GetMapping("/{id}/sessions")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> sessions(@PathVariable UUID id) {
        activity(id);
        List<ActivitySession> sessions = sessionRepo.findByActivityIdOrderBySessionDateDesc(id);
        Map<UUID, List<ActivityAttendance>> byS = sessions.isEmpty() ? Map.of()
                : attendanceRepo.findBySessionIdIn(sessions.stream().map(ActivitySession::getId).toList())
                        .stream().collect(Collectors.groupingBy(x -> x.getSession().getId()));
        return sessions.stream().map(s -> {
            List<ActivityAttendance> rows = byS.getOrDefault(s.getId(), List.of());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("date", s.getSessionDate());
            m.put("notes", s.getNotes());
            m.put("present", rows.stream().filter(x -> "PRESENT".equals(x.getStatus())).count());
            m.put("absent", rows.stream().filter(x -> "ABSENT".equals(x.getStatus())).count());
            m.put("excused", rows.stream().filter(x -> "EXCUSED".equals(x.getStatus())).count());
            return m;
        }).toList();
    }

    /** The register for one date: current roster (plus anyone already marked) with their status. */
    @GetMapping("/{id}/register")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public Map<String, Object> register(@PathVariable UUID id, @RequestParam LocalDate date) {
        activity(id);
        ActivitySession s = sessionRepo.findByActivityIdAndSessionDate(id, date).orElse(null);
        Map<UUID, String> marked = s == null ? Map.of() : attendanceRepo.findBySessionId(s.getId()).stream()
                .collect(Collectors.toMap(x -> x.getPupil().getId(), ActivityAttendance::getStatus));
        Map<UUID, Pupil> people = new LinkedHashMap<>();
        for (ActivityEnrollment e : enrollmentRepo.findByActivityIdOrderByStartDateDesc(id)) {
            boolean onRoll = !e.getStartDate().isAfter(date) && (e.getEndDate() == null || !e.getEndDate().isBefore(date));
            if (onRoll || marked.containsKey(e.getPupil().getId())) people.putIfAbsent(e.getPupil().getId(), e.getPupil());
        }
        List<Map<String, Object>> rows = people.values().stream()
                .sorted(Comparator.comparing(Pupil::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(p -> {
                    Map<String, Object> m = pupilBrief(p);
                    m.put("status", marked.get(p.getId()));
                    return m;
                }).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", s != null ? s.getId() : null);
        out.put("date", date);
        out.put("notes", s != null ? s.getNotes() : null);
        out.put("rows", rows);
        return out;
    }

    @PutMapping("/{id}/register")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> saveRegister(@PathVariable UUID id, @RequestBody RegisterReq req, Authentication auth) {
        Activity a = activity(id);
        assertCanManage(a, auth);
        if (req.getDate() == null) throw new IllegalArgumentException("Choose the session date");
        if (req.getDate().isAfter(LocalDate.now())) throw new IllegalArgumentException("You can't take a register for a future date");
        // Only pupils on the roll that day: joined on or before it and not yet left.
        LocalDate day = req.getDate();
        Set<UUID> rosterIds = enrollmentRepo.findByActivityIdOrderByStartDateDesc(id).stream()
                .filter(e -> !e.getStartDate().isAfter(day) && (e.getEndDate() == null || !e.getEndDate().isBefore(day)))
                .map(e -> e.getPupil().getId()).collect(Collectors.toSet());
        ActivitySession s = sessionRepo.findByActivityIdAndSessionDate(id, req.getDate())
                .orElseGet(() -> ActivitySession.builder().activity(a).sessionDate(req.getDate()).build());
        s.setNotes(blankToNull(req.getNotes()));
        s.setRecordedBy(currentUserId(auth));
        s = sessionRepo.save(s);
        Map<UUID, ActivityAttendance> existing = attendanceRepo.findBySessionId(s.getId()).stream()
                .collect(Collectors.toMap(x -> x.getPupil().getId(), x -> x));
        for (RegisterRow row : Optional.ofNullable(req.getRecords()).orElse(List.of())) {
            if (row.getPupilId() == null || !rosterIds.contains(row.getPupilId())) {
                throw new IllegalArgumentException("Only pupils enrolled in this activity on that date can be marked");
            }
            String status = row.getStatus() == null ? null : row.getStatus().toUpperCase(Locale.ROOT);
            if (status == null || !ATTENDANCE.contains(status)) throw new IllegalArgumentException("Status must be PRESENT, ABSENT or EXCUSED");
            ActivityAttendance att = existing.get(row.getPupilId());
            if (att == null) {
                att = ActivityAttendance.builder().session(s)
                        .pupil(pupilRepo.getReferenceById(row.getPupilId())).status(status).build();
            } else {
                att.setStatus(status);
            }
            attendanceRepo.save(att);
        }
        audit.log("ACTIVITY_REGISTER", "ActivitySession", s.getId().toString(), a.getName() + " " + req.getDate());
        return register(id, req.getDate());
    }

    @DeleteMapping("/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public void deleteSession(@PathVariable UUID sessionId, Authentication auth) {
        ActivitySession s = sessionRepo.findById(sessionId).orElseThrow(() -> new EntityNotFoundException("Session not found"));
        assertCanManage(s.getActivity(), auth);
        sessionRepo.delete(s);
        audit.log("DELETE_ACTIVITY_SESSION", "ActivitySession", sessionId.toString(), s.getActivity().getName() + " " + s.getSessionDate());
    }

    // ───────────────────────────── Achievements ─────────────────────────────

    @GetMapping("/achievements")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> achievements(@RequestParam(required = false) UUID pupilId,
                                                  @RequestParam(required = false) UUID activityId,
                                                  @RequestParam(required = false) UUID termId) {
        List<ActivityAchievement> list = pupilId != null ? achievementRepo.findByPupilIdOrderByAchievedOnDesc(pupilId)
                : activityId != null ? achievementRepo.findByActivityIdOrderByAchievedOnDesc(activityId)
                : achievementRepo.findAllByOrderByAchievedOnDesc();
        return list.stream()
                .filter(x -> activityId == null || (x.getActivity() != null && x.getActivity().getId().equals(activityId)))
                .filter(x -> termId == null || (x.getTerm() != null && x.getTerm().getId().equals(termId)))
                .map(this::achievementDto).toList();
    }

    @PostMapping("/achievements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> createAchievement(@RequestBody AchievementReq req, Authentication auth) {
        ActivityAchievement x = new ActivityAchievement();
        applyAchievement(x, req, auth);
        x = achievementRepo.save(x);
        audit.log("CREATE_ACHIEVEMENT", "ActivityAchievement", x.getId().toString(), x.getPupil().getFullName() + " — " + x.getTitle());
        return achievementDto(x);
    }

    @PutMapping("/achievements/{achievementId}")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public Map<String, Object> updateAchievement(@PathVariable UUID achievementId, @RequestBody AchievementReq req, Authentication auth) {
        ActivityAchievement x = achievementRepo.findById(achievementId).orElseThrow(() -> new EntityNotFoundException("Achievement not found"));
        assertCanManageAchievement(x.getActivity(), auth);
        applyAchievement(x, req, auth);
        return achievementDto(achievementRepo.save(x));
    }

    @DeleteMapping("/achievements/{achievementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional
    public void deleteAchievement(@PathVariable UUID achievementId, Authentication auth) {
        ActivityAchievement x = achievementRepo.findById(achievementId).orElseThrow(() -> new EntityNotFoundException("Achievement not found"));
        assertCanManageAchievement(x.getActivity(), auth);
        achievementRepo.delete(x);
        audit.log("DELETE_ACHIEVEMENT", "ActivityAchievement", achievementId.toString(), x.getTitle());
    }

    // ───────────────────────────── Pupil / parent / report views ─────────────────────────────

    /** Everything about one pupil: enrolments (with attendance rate), and achievements. */
    @GetMapping("/pupil/{pupilId}")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('activities:manage')")
    @Transactional(readOnly = true)
    public Map<String, Object> forPupil(@PathVariable UUID pupilId, @RequestParam(required = false) UUID termId, Authentication auth) {
        Pupil p = pupilRepo.findById(pupilId).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        Set<UUID> scope = scopeService.restrictedClassIds(auth);
        if (scope != null && (p.getSchoolClass() == null || !scope.contains(p.getSchoolClass().getId()))) {
            // A class-scoped teacher still sees pupils from other classes in the activities they run.
            UUID me = currentUserId(auth);
            boolean runsOne = enrollmentRepo.findByPupilIdOrderByStartDateDesc(pupilId).stream()
                    .anyMatch(e -> isTeacherInCharge(e.getActivity(), me));
            if (!runsOne) throw new AccessDeniedException("This pupil is outside your classes");
        }
        return pupilSummary(List.of(p), termId).get(0);
    }

    /** Activities and achievements for a whole class, for printing report cards. */
    @GetMapping("/report")
    @PreAuthorize("@perm.has('activities:view') or @perm.has('report_cards:view')")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> report(@RequestParam UUID classId, @RequestParam(required = false) UUID termId, Authentication auth) {
        scopeService.assertInScope(scopeService.restrictedClassIds(auth), classId);
        List<Pupil> pupils = pupilRepo.findBySchoolClassId(classId);
        return pupils.isEmpty() ? List.of() : pupilSummary(pupils, termId);
    }

    /** Parent portal: the signed-in parent's children only. No staff permission needed. */
    @GetMapping("/my-children")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> myChildren(@AuthenticationPrincipal UserDetails principal,
                                                @RequestParam(required = false) UUID termId) {
        List<Pupil> children = parentPortal.children(principal);
        return children.isEmpty() ? List.of() : pupilSummary(children, termId);
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private List<Map<String, Object>> pupilSummary(List<Pupil> pupils, UUID termId) {
        List<UUID> ids = pupils.stream().map(Pupil::getId).toList();
        Term term = termId != null ? termRepo.findById(termId).orElse(null) : null;
        Map<UUID, List<ActivityEnrollment>> enr = enrollmentRepo.findByPupilIdInOrderByStartDateDesc(ids).stream()
                .filter(e -> term == null || overlaps(e, term))
                .collect(Collectors.groupingBy(e -> e.getPupil().getId()));
        Map<UUID, List<ActivityAchievement>> ach = achievementRepo.findByPupilIdInOrderByAchievedOnDesc(ids).stream()
                .filter(x -> term == null || inTerm(x, term))
                .collect(Collectors.groupingBy(x -> x.getPupil().getId()));
        // attendance per pupil per activity (optionally within the term)
        Map<String, int[]> att = new HashMap<>();
        for (ActivityAttendance a : attendanceRepo.findByPupilIdIn(ids)) {
            LocalDate d = a.getSession().getSessionDate();
            if (term != null && (d.isBefore(term.getStartDate()) || d.isAfter(term.getEndDate()))) continue;
            int[] c = att.computeIfAbsent(a.getPupil().getId() + "|" + a.getSession().getActivity().getId(), k -> new int[2]);
            c[1]++;
            if ("PRESENT".equals(a.getStatus())) c[0]++;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Pupil p : pupils) {
            Map<String, Object> m = pupilBrief(p);
            m.put("enrollments", enr.getOrDefault(p.getId(), List.of()).stream().map(e -> {
                Map<String, Object> em = enrollmentDto(e);
                Activity a = e.getActivity();
                em.put("schedule", schedule(a));
                em.put("venue", a.getVenue());
                em.put("category", a.getCategory());
                em.put("teacherName", a.getTeacher() != null ? a.getTeacher().getFullName() : null);
                int[] c = att.get(p.getId() + "|" + a.getId());
                em.put("sessionsMarked", c != null ? c[1] : 0);
                em.put("sessionsPresent", c != null ? c[0] : 0);
                return em;
            }).toList());
            m.put("achievements", ach.getOrDefault(p.getId(), List.of()).stream().map(this::achievementDto).toList());
            out.add(m);
        }
        return out;
    }

    private static boolean overlaps(ActivityEnrollment e, Term t) {
        if (t.getStartDate() == null || t.getEndDate() == null) return true;
        return !e.getStartDate().isAfter(t.getEndDate()) && (e.getEndDate() == null || !e.getEndDate().isBefore(t.getStartDate()));
    }

    private static boolean inTerm(ActivityAchievement x, Term t) {
        if (x.getTerm() != null) return x.getTerm().getId().equals(t.getId());
        if (x.getAchievedOn() == null || t.getStartDate() == null || t.getEndDate() == null) return false;
        return !x.getAchievedOn().isBefore(t.getStartDate()) && !x.getAchievedOn().isAfter(t.getEndDate());
    }

    private void apply(Activity a, ActivityReq req) {
        String name = trim(req.getName());
        if (!StringUtils.hasText(name)) throw new IllegalArgumentException("Name is required");
        String category = req.getCategory() == null ? "CLUB" : req.getCategory().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) throw new IllegalArgumentException("Unknown category: " + req.getCategory());
        if (req.getCapacity() != null && req.getCapacity() <= 0) throw new IllegalArgumentException("Capacity must be more than zero");
        if (req.getFee() != null && req.getFee().signum() < 0) throw new IllegalArgumentException("Fee can't be negative");
        if (req.getStartTime() != null && req.getEndTime() != null && !req.getEndTime().isAfter(req.getStartTime())) {
            throw new IllegalArgumentException("End time must be after start time");
        }
        String days = null;
        if (req.getMeetingDays() != null && !req.getMeetingDays().isEmpty()) {
            List<String> norm = req.getMeetingDays().stream().map(d -> d.trim().toUpperCase(Locale.ROOT)).distinct().toList();
            for (String d : norm) if (!DAYS.contains(d)) throw new IllegalArgumentException("Unknown day: " + d);
            List<String> order = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
            days = norm.stream().sorted(Comparator.comparingInt(order::indexOf)).collect(Collectors.joining(","));
        }
        a.setName(name);
        a.setCategory(category);
        a.setDescription(blankToNull(req.getDescription()));
        a.setTeacher(req.getTeacherId() != null
                ? staffRepo.findById(req.getTeacherId()).orElseThrow(() -> new EntityNotFoundException("Teacher not found"))
                : null);
        a.setMeetingDays(days);
        a.setStartTime(req.getStartTime());
        a.setEndTime(req.getEndTime());
        a.setVenue(blankToNull(req.getVenue()));
        a.setCapacity(req.getCapacity());
        a.setFee(req.getFee() != null && req.getFee().signum() > 0 ? req.getFee() : null);
        if (req.getActive() != null) a.setActive(req.getActive());
        Set<SchoolClass> classes = new HashSet<>();
        for (UUID cid : Optional.ofNullable(req.getClassIds()).orElse(List.of())) {
            classes.add(classRepo.findById(cid).orElseThrow(() -> new EntityNotFoundException("Class not found")));
        }
        if (a.getId() != null && a.getCapacity() != null
                && enrollmentRepo.countByActivityIdAndStatus(a.getId(), ActivityEnrollment.ACTIVE) > a.getCapacity()) {
            throw new IllegalArgumentException("More pupils are already enrolled than that capacity allows");
        }
        a.getEligibleClasses().clear();
        a.getEligibleClasses().addAll(classes);
    }

    private void applyAchievement(ActivityAchievement x, AchievementReq req, Authentication auth) {
        if (req.getPupilId() == null) throw new IllegalArgumentException("Choose a pupil");
        if (!StringUtils.hasText(req.getTitle())) throw new IllegalArgumentException("Title is required");
        String level = req.getLevel() == null ? "SCHOOL" : req.getLevel().trim().toUpperCase(Locale.ROOT);
        if (!LEVELS.contains(level)) throw new IllegalArgumentException("Unknown level: " + req.getLevel());
        Activity act = req.getActivityId() != null ? activity(req.getActivityId()) : null;
        assertCanManageAchievement(act, auth);
        Pupil p = pupilRepo.findById(req.getPupilId()).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        if (act != null && !perm.has("activities:manage")
                && enrollmentRepo.findByPupilIdOrderByStartDateDesc(p.getId()).stream().noneMatch(e -> e.getActivity().getId().equals(act.getId()))) {
            throw new IllegalArgumentException("That pupil has never been enrolled in this activity");
        }
        x.setPupil(p);
        x.setActivity(act);
        x.setTerm(req.getTermId() != null
                ? termRepo.findById(req.getTermId()).orElseThrow(() -> new EntityNotFoundException("Term not found"))
                : termRepo.findByIsCurrentTrue().orElse(null));
        x.setTitle(req.getTitle().trim());
        x.setAward(blankToNull(req.getAward()));
        x.setLevel(level);
        x.setAchievedOn(req.getAchievedOn() != null ? req.getAchievedOn() : LocalDate.now());
        x.setDescription(blankToNull(req.getDescription()));
        x.setCertificateUrl(blankToNull(req.getCertificateUrl()));
    }

    private Map<String, Object> activityDto(Activity a, UUID me) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("name", a.getName());
        m.put("category", a.getCategory());
        m.put("description", a.getDescription());
        m.put("teacherId", a.getTeacher() != null ? a.getTeacher().getId() : null);
        m.put("teacherName", a.getTeacher() != null ? a.getTeacher().getFullName() : null);
        m.put("meetingDays", a.getMeetingDays() != null ? List.of(a.getMeetingDays().split(",")) : List.of());
        m.put("startTime", a.getStartTime());
        m.put("endTime", a.getEndTime());
        m.put("schedule", schedule(a));
        m.put("venue", a.getVenue());
        m.put("capacity", a.getCapacity());
        m.put("fee", a.getFee());
        m.put("active", a.isActive());
        m.put("classes", a.getEligibleClasses().stream()
                .sorted(Comparator.comparingInt(SchoolClass::getLevelOrder).thenComparing(SchoolClass::getName))
                .map(c -> Map.of("id", c.getId(), "name", classLabel(c))).toList());
        m.put("enrolledCount", enrollmentRepo.countByActivityIdAndStatus(a.getId(), ActivityEnrollment.ACTIVE));
        m.put("canManage", perm.has("activities:manage") || isTeacherInCharge(a, me));
        return m;
    }

    private Map<String, Object> enrollmentDto(ActivityEnrollment e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("activityId", e.getActivity().getId());
        m.put("activityName", e.getActivity().getName());
        m.put("pupil", pupilBrief(e.getPupil()));
        m.put("role", e.getRole());
        m.put("startDate", e.getStartDate());
        m.put("endDate", e.getEndDate());
        m.put("status", e.getStatus());
        m.put("notes", e.getNotes());
        Invoice inv = e.getInvoice();
        m.put("invoice", inv == null ? null : Map.of("id", inv.getId(), "invoiceNo", inv.getInvoiceNo(),
                "total", inv.getTotal(), "paid", inv.getPaid(), "status", inv.getStatus().name()));
        return m;
    }

    private Map<String, Object> achievementDto(ActivityAchievement x) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", x.getId());
        m.put("pupil", pupilBrief(x.getPupil()));
        m.put("activityId", x.getActivity() != null ? x.getActivity().getId() : null);
        m.put("activityName", x.getActivity() != null ? x.getActivity().getName() : null);
        m.put("termId", x.getTerm() != null ? x.getTerm().getId() : null);
        m.put("termName", x.getTerm() != null ? x.getTerm().getName() : null);
        m.put("title", x.getTitle());
        m.put("award", x.getAward());
        m.put("level", x.getLevel());
        m.put("achievedOn", x.getAchievedOn());
        m.put("description", x.getDescription());
        m.put("certificateUrl", x.getCertificateUrl());
        return m;
    }

    private Map<String, Object> pupilBrief(Pupil p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("fullName", p.getFullName());
        m.put("admissionNo", p.getAdmissionNo());
        m.put("classId", p.getSchoolClass() != null ? p.getSchoolClass().getId() : null);
        m.put("className", p.getSchoolClass() != null ? classLabel(p.getSchoolClass()) : null);
        return m;
    }

    private static String schedule(Activity a) {
        StringBuilder sb = new StringBuilder();
        if (a.getMeetingDays() != null) {
            sb.append(Arrays.stream(a.getMeetingDays().split(","))
                    .map(d -> d.charAt(0) + d.substring(1).toLowerCase(Locale.ROOT)).collect(Collectors.joining(", ")));
        }
        if (a.getStartTime() != null) {
            if (!sb.isEmpty()) sb.append(" · ");
            sb.append(fmt(a.getStartTime()));
            if (a.getEndTime() != null) sb.append("–").append(fmt(a.getEndTime()));
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private static String fmt(LocalTime t) { return String.format("%02d:%02d", t.getHour(), t.getMinute()); }

    private static String classLabel(SchoolClass c) {
        return c.getName() + (StringUtils.hasText(c.getStream()) ? " " + c.getStream() : "");
    }

    private boolean isTeacherInCharge(Activity a, UUID userId) {
        return userId != null && a.getTeacher() != null && userId.equals(a.getTeacher().getUserId());
    }

    private void assertCanManage(Activity a, Authentication auth) {
        if (perm.has("activities:manage") || isTeacherInCharge(a, currentUserId(auth))) return;
        throw new AccessDeniedException("Only the teacher in charge or an administrator can change this activity");
    }

    private void assertCanManageAchievement(Activity a, Authentication auth) {
        if (perm.has("activities:manage")) return;
        if (a != null && isTeacherInCharge(a, currentUserId(auth))) return;
        throw new AccessDeniedException("Only the teacher in charge of the activity or an administrator can record achievements");
    }

    private UUID currentUserId(Authentication auth) {
        if (auth == null) return null;
        return userRepo.findByEmail(auth.getName()).map(AppUser::getId).orElse(null);
    }

    private Activity activity(UUID id) {
        return activityRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Activity not found"));
    }

    private ActivityEnrollment enrollment(UUID id) {
        return enrollmentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Enrolment not found"));
    }

    private static boolean sameAmount(BigDecimal x, BigDecimal y) {
        return x == null ? y == null : y != null && x.compareTo(y) == 0;
    }

    private static String trim(String s) { return s == null ? null : s.trim(); }

    private static String blankToNull(String s) { return StringUtils.hasText(s) ? s.trim() : null; }

    @Data public static class ActivityReq {
        private String name;
        private String category;
        private String description;
        private UUID teacherId;
        private List<String> meetingDays;
        private LocalTime startTime;
        private LocalTime endTime;
        private String venue;
        private Integer capacity;
        private BigDecimal fee;
        private Boolean active;
        private List<UUID> classIds;
    }

    @Data public static class EnrollReq {
        private List<UUID> pupilIds;
        private String role;
        private LocalDate startDate;
        private String notes;
        /** Raise the activity fee invoice (once per term). Defaults to true. */
        private boolean bill = true;
    }

    @Data public static class EnrollmentUpdateReq { private String role; private String notes; }

    @Data public static class WithdrawReq {
        private LocalDate endDate;
        /** Remove the activity-fee invoice if nothing has been paid on it yet. Defaults to true. */
        private boolean removeUnpaidInvoice = true;
    }

    @Data public static class RegisterReq { private LocalDate date; private String notes; private List<RegisterRow> records; }

    @Data public static class RegisterRow { private UUID pupilId; private String status; }

    @Data public static class AchievementReq {
        private UUID pupilId;
        private UUID activityId;
        private UUID termId;
        private String title;
        private String award;
        private String level;
        private LocalDate achievedOn;
        private String description;
        private String certificateUrl;
    }
}
