package com.faceattendance.school;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface ClassRepository extends JpaRepository<SchoolClass, Long> {
    @Query(value = "SELECT c.* FROM classes c JOIN class_teachers t ON t.class_id = c.id WHERE t.user_id = :teacherId",
            countQuery = "SELECT count(*) FROM class_teachers t WHERE t.user_id = :teacherId", nativeQuery = true)
    Page<SchoolClass> findByTeacher(@Param("teacherId") long teacherId, Pageable pageable);
}
