package com.summitschool.hub.repository;

import com.summitschool.hub.entity.Mark;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MarkRepository extends JpaRepository<Mark, UUID> {
    List<Mark> findByExamId(UUID examId);
    List<Mark> findByPupilId(UUID pupilId);
    List<Mark> findByPupilIdAndExamId(UUID pupilId, UUID examId);
    List<Mark> findByPupilIdInAndExamId(List<UUID> pupilIds, UUID examId);
    Optional<Mark> findByPupilIdAndExamIdAndSubjectId(UUID pupilId, UUID examId, UUID subjectId);

    @Query("""
            SELECT m FROM Mark m
            JOIN FETCH m.exam e
            LEFT JOIN FETCH e.term t
            LEFT JOIN FETCH t.academicYear
            JOIN FETCH m.subject
            WHERE m.pupil.id = :pupilId
            ORDER BY e.examDate DESC, e.name, m.subject.name
            """)
    List<Mark> findReportCardMarks(@Param("pupilId") UUID pupilId);

    @Query("""
            SELECT m FROM Mark m
            JOIN FETCH m.exam e
            JOIN FETCH m.subject
            WHERE e.term.id = :termId AND m.pupil.schoolClass.id = :classId
            """)
    List<Mark> findByTermIdAndClassId(@Param("termId") UUID termId, @Param("classId") UUID classId);

    /**
     * Flat rows for results trends: one per mark in a term-report assessment (Test 1, Test 2,
     * Mid Term, End of Term). Columns: termId, termName, termStart, yearName, classId, className,
     * classStream, classLevel, subjectId, subjectName, pupilId, score, outOf, classSection.
     * A projection rather than entities so years of marks stay cheap to load.
     */
    @Query("""
            SELECT t.id, t.name, t.startDate, y.name, c.id, c.name, c.stream, c.levelOrder,
                   s.id, s.name, p.id, m.score, e.outOf, c.section
            FROM Mark m
            JOIN m.exam e
            JOIN e.term t
            JOIN t.academicYear y
            JOIN m.subject s
            JOIN m.pupil p
            LEFT JOIN p.schoolClass c
            WHERE e.assessmentType IN :types
            """)
    List<Object[]> findTrendRows(@Param("types") java.util.Collection<com.summitschool.hub.entity.enums.AssessmentType> types);

    /**
     * Rows for department analysis: marks in term-report assessments, for subjects that belong to
     * a department, in SECONDARY classes only. Columns: termId, termName, termStart, yearName,
     * classId, className, classStream, classLevel, subjectId, subjectName, departmentId,
     * departmentName, pupilId, score, outOf.
     */
    @Query("""
            SELECT t.id, t.name, t.startDate, y.name, c.id, c.name, c.stream, c.levelOrder,
                   s.id, s.name, d.id, d.name, p.id, m.score, e.outOf
            FROM Mark m
            JOIN m.exam e
            JOIN e.term t
            JOIN t.academicYear y
            JOIN m.subject s
            JOIN s.department d
            JOIN m.pupil p
            JOIN p.schoolClass c
            WHERE e.assessmentType IN :types AND c.section <> 'PRIMARY'
            """)
    List<Object[]> findDepartmentRows(@Param("types") java.util.Collection<com.summitschool.hub.entity.enums.AssessmentType> types);
}
