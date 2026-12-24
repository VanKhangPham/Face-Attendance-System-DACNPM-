package com.faceattendance.school;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SchoolServiceTest {
    StudentRepository students = mock(StudentRepository.class);
    ClassRepository classes = mock(ClassRepository.class);
    EnrollmentRepository enrollments = mock(EnrollmentRepository.class);
    com.faceattendance.auth.ClassAccess access = mock(com.faceattendance.auth.ClassAccess.class);
    com.faceattendance.attendance.AiClient ai = mock(com.faceattendance.attendance.AiClient.class);
    SchoolService service = new SchoolService(students, classes, enrollments, access, ai);

    @Test void missingStudentIs404() {
        when(students.findById(4L)).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () -> service.getStudent(4));
        assertEquals(404, error.getStatusCode().value());
    }
    @Test void memberCannotBeDeleted() {
        when(students.findById(1L)).thenReturn(Optional.of(new Student("SV001", "Test")));
        when(enrollments.existsByStudentId(1)).thenReturn(true);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.deleteStudent(1)).getStatusCode().value());
        verify(students, never()).delete(any());
        verifyNoInteractions(ai);
    }
    @Test void deletingStudentAlsoDeletesFaceButNotWhenHistoryBlocksIt() {
        when(students.findById(1L)).thenReturn(Optional.of(new Student("SV001", "Test")));
        service.deleteStudent(1);
        verify(ai).deleteRegistration("SV001");
        clearInvocations(ai);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("fk")).when(students).flush();
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.deleteStudent(1)).getStatusCode().value());
        verifyNoInteractions(ai);
    }
    @Test void classWithMembersOrHistoryCannotBeDeleted() {
        var item = new SchoolClass("C1", "Class");
        when(classes.findById(2L)).thenReturn(Optional.of(item));
        when(enrollments.existsByClassId(2)).thenReturn(true);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.deleteClass(2)).getStatusCode().value());
        verify(classes, never()).delete(any());
        when(enrollments.existsByClassId(2)).thenReturn(false);
        service.deleteClass(2);
        verify(classes).delete(item);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("fk")).when(classes).flush();
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.deleteClass(2)).getStatusCode().value());
    }
    @Test void repeatedSubjectInOneClassIs409() {
        when(classes.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("unique"));
        var error = assertThrows(ResponseStatusException.class, () -> service.addClass("c1", "Toán", null));
        assertEquals(409, error.getStatusCode().value());
        assertEquals("Lớp C1 đã có môn \"Toán\"", error.getReason());
    }
    @Test void teacherIsAssignedToClassTheyCreate() {
        var saved = new SchoolClass("C1", "Class"); saved.id = 7L;
        when(classes.saveAndFlush(any())).thenReturn(saved);
        service.addClass("c1", "Class", 5L);
        verify(access).assign(7, 5);
        service.addClass("c1", "Class", null);
        verifyNoMoreInteractions(access);
    }
    @Test void enrollmentRequiresBothRecordsAndIsIdempotent() {
        when(students.findById(1L)).thenReturn(Optional.of(new Student("SV001", "Test")));
        when(classes.findById(2L)).thenReturn(Optional.of(new SchoolClass("C1", "Class")));
        when(enrollments.findByClassIdAndStudentId(2, 1)).thenReturn(Optional.of(new Enrollment(2, 1)));
        service.enroll(2, 1);
        verify(enrollments, never()).saveAndFlush(any());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.enroll(9, 1)).getStatusCode().value());
    }
    @Test void pageLimitsAndReservedCodes() {
        assertThrows(ResponseStatusException.class, () -> service.students(0, 101));
        assertThrows(ResponseStatusException.class, () -> service.students(-1, 10));
        assertThrows(ResponseStatusException.class, () -> service.addStudent("con", "Test"));
    }
}
