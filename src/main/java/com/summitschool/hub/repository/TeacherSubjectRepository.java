package com.summitschool.hub.repository;

import com.summitschool.hub.entity.TeacherSubject;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TeacherSubjectRepository extends JpaRepository<TeacherSubject, UUID> {

    @Query("""
            select ts from TeacherSubject ts
            join fetch ts.teacher join fetch ts.subject s join fetch ts.schoolClass c
            order by c.levelOrder, c.name, s.name
            """)
    List<TeacherSubject> findAllFetched();

    @Query("""
            select ts from TeacherSubject ts
            join fetch ts.teacher t join fetch ts.subject join fetch ts.schoolClass
            where t.userId = :userId
            """)
    List<TeacherSubject> findByTeacherUserId(UUID userId);

    @Query("select ts.schoolClass.id from TeacherSubject ts where ts.teacher.userId = :userId")
    List<UUID> findClassIdsByTeacherUserId(UUID userId);

    boolean existsByTeacherIdAndSubjectIdAndSchoolClassId(UUID teacherId, UUID subjectId, UUID classId);

    boolean existsByTeacherUserIdAndSubjectIdAndSchoolClassId(UUID userId, UUID subjectId, UUID classId);

    List<TeacherSubject> findBySchoolClassIdIn(Collection<UUID> classIds);
}
