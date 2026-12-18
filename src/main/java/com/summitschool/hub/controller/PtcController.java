package com.summitschool.hub.controller;

import com.summitschool.hub.entity.*;
import com.summitschool.hub.repository.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import com.summitschool.hub.service.PermissionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/ptc")
@RequiredArgsConstructor
@Tag(name = "PTC Meetings")
public class PtcController {

    private final PtcSessionRepository sessionRepo;
    private final PtcMeetingRepository meetingRepo;
    private final StaffRepository staffRepo;
    private final GuardianRepository guardianRepo;
    private final PupilRepository pupilRepo;
    private final TermRepository termRepo;
    private final AppUserRepository userRepo;
    private final PermissionService perm;

    // ─── Sessions ────────────────────────────────────────────────────────────

    @GetMapping("/sessions")
    public List<PtcSession> listSessions() {
        return sessionRepo.findAllByOrderBySessionDateDesc();
    }

    @PreAuthorize("@perm.has('ptc:manage')")
    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public PtcSession createSession(@RequestBody SessionRequest req) {
        Term term = req.getTermId() != null ? termRepo.findById(req.getTermId()).orElse(null) : null;
        return sessionRepo.save(PtcSession.builder()
                .title(req.getTitle())
                .sessionDate(req.getSessionDate())
                .venue(req.getVenue())
                .description(req.getDescription())
                .startTime(req.getStartTime())
                .endTime(req.getEndTime())
                .term(term)
                .build());
    }

    @PreAuthorize("@perm.has('ptc:manage')")
    @PutMapping("/sessions/{id}")
    public PtcSession updateSession(@PathVariable UUID id, @RequestBody SessionRequest req) {
        PtcSession s = sessionRepo.findById(id).orElseThrow(EntityNotFoundException::new);
        Term term = req.getTermId() != null ? termRepo.findById(req.getTermId()).orElse(null) : null;
        s.setTitle(req.getTitle());
        s.setSessionDate(req.getSessionDate());
        s.setVenue(req.getVenue());
        s.setDescription(req.getDescription());
        s.setStartTime(req.getStartTime());
        s.setEndTime(req.getEndTime());
        s.setTerm(term);
        return sessionRepo.save(s);
    }

    @PreAuthorize("@perm.has('ptc:manage')")
    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSession(@PathVariable UUID id) {
        sessionRepo.deleteById(id);
    }

    // ─── Meetings ─────────────────────────────────────────────────────────────

    // Every meeting school-wide, including other guardians' phone numbers and private
    // meeting/agenda notes — this is the admin "All Meetings" view, not a personal one
    // (those are /meetings/my and /meetings/me below), so it must not be left open to
    // any authenticated user the way it previously was.
    @PreAuthorize("@perm.has('ptc:manage')")
    @GetMapping("/meetings")
    public List<PtcMeeting> listMeetings(@RequestParam(required = false) UUID sessionId) {
        if (sessionId != null) return meetingRepo.findBySessionIdOrderByMeetingDateAscStartTimeAsc(sessionId);
        return meetingRepo.findAllByOrderByMeetingDateDescStartTimeAsc();
    }

    /** Teacher: their own scheduled meetings. */
    @GetMapping("/meetings/my")
    public List<PtcMeeting> myMeetings(@AuthenticationPrincipal UserDetails principal) {
        AppUser user = userRepo.findByEmail(principal.getUsername()).orElse(null);
        if (user == null) return List.of();
        Staff staff = staffRepo.findByUserId(user.getId()).orElse(null);
        if (staff == null) return List.of();
        return meetingRepo.findByStaffIdOrderByMeetingDateAscStartTimeAsc(staff.getId());
    }

    /** Parent/guardian: their own scheduled meetings. */
    @GetMapping("/meetings/me")
    public List<PtcMeeting> parentMeetings(@AuthenticationPrincipal UserDetails principal) {
        Guardian g = guardianRepo.findByEmail(principal.getUsername()).orElse(null);
        if (g == null) return List.of();
        return meetingRepo.findByGuardianIdOrderByMeetingDateAscStartTimeAsc(g.getId());
    }

    @PreAuthorize("@perm.has('ptc:manage')")
    @PostMapping("/meetings")
    @ResponseStatus(HttpStatus.CREATED)
    public PtcMeeting createMeeting(@RequestBody MeetingRequest req) {
        Staff staff = staffRepo.findById(req.getStaffId()).orElseThrow(EntityNotFoundException::new);
        Guardian guardian = guardianRepo.findById(req.getGuardianId()).orElseThrow(EntityNotFoundException::new);
        Pupil pupil = req.getPupilId() != null ? pupilRepo.findById(req.getPupilId()).orElse(null) : null;
        PtcSession session = req.getSessionId() != null ? sessionRepo.findById(req.getSessionId()).orElse(null) : null;
        return meetingRepo.save(PtcMeeting.builder()
                .session(session)
                .staff(staff)
                .guardian(guardian)
                .pupil(pupil)
                .meetingDate(req.getMeetingDate())
                .startTime(req.getStartTime())
                .endTime(req.getEndTime())
                .venue(req.getVenue())
                .agenda(req.getAgenda())
                .status("SCHEDULED")
                .build());
    }

    // ptc:manage may edit everything. The meeting's own teacher (no ptc:manage) may still record
    // the outcome — status and teacher notes — which is exactly what the Meetings page's teacher
    // view offers; previously that view's Update button always came back 403.
    @PutMapping("/meetings/{id}")
    public PtcMeeting updateMeeting(@PathVariable UUID id, @RequestBody MeetingUpdateRequest req,
                                    @AuthenticationPrincipal UserDetails principal) {
        PtcMeeting m = meetingRepo.findById(id).orElseThrow(EntityNotFoundException::new);
        if (!perm.has("ptc:manage")) {
            UUID userId = userRepo.findByEmail(principal.getUsername()).map(AppUser::getId).orElse(null);
            boolean ownMeeting = userId != null && m.getStaff() != null && userId.equals(m.getStaff().getUserId());
            if (!ownMeeting) throw new AccessDeniedException("You can only update your own meetings.");
            if (req.getStatus() != null)       m.setStatus(req.getStatus());
            if (req.getTeacherNotes() != null) m.setTeacherNotes(req.getTeacherNotes());
            return meetingRepo.save(m);
        }
        if (req.getStatus() != null)       m.setStatus(req.getStatus());
        if (req.getTeacherNotes() != null) m.setTeacherNotes(req.getTeacherNotes());
        if (req.getAdminNotes() != null)   m.setAdminNotes(req.getAdminNotes());
        if (req.getAgenda() != null)       m.setAgenda(req.getAgenda());
        if (req.getVenue() != null)        m.setVenue(req.getVenue());
        if (req.getMeetingDate() != null)  m.setMeetingDate(req.getMeetingDate());
        if (req.getStartTime() != null)    m.setStartTime(req.getStartTime());
        if (req.getEndTime() != null)      m.setEndTime(req.getEndTime());
        return meetingRepo.save(m);
    }

    @PreAuthorize("@perm.has('ptc:manage')")
    @DeleteMapping("/meetings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMeeting(@PathVariable UUID id) {
        meetingRepo.deleteById(id);
    }

    // ─── DTOs ─────────────────────────────────────────────────────────────────

    @Data static class SessionRequest {
        private String title;
        private LocalDate sessionDate;
        private String venue;
        private String description;
        private LocalTime startTime;
        private LocalTime endTime;
        private UUID termId;
    }

    @Data static class MeetingRequest {
        private UUID sessionId;
        private UUID staffId;
        private UUID guardianId;
        private UUID pupilId;
        private LocalDate meetingDate;
        private LocalTime startTime;
        private LocalTime endTime;
        private String venue;
        private String agenda;
    }

    @Data static class MeetingUpdateRequest {
        private String status;
        private String teacherNotes;
        private String adminNotes;
        private String agenda;
        private String venue;
        private LocalDate meetingDate;
        private LocalTime startTime;
        private LocalTime endTime;
    }
}
