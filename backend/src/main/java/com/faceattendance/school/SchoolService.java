package com.faceattendance.school;

import com.faceattendance.attendance.AiClient;
import com.faceattendance.auth.ClassAccess;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class SchoolService {
    private final StudentRepository students;
    private final ClassRepository classes;
    private final EnrollmentRepository enrollments;
    private final ClassAccess access;
    private final AiClient ai;
    public SchoolService(StudentRepository students, ClassRepository classes, EnrollmentRepository enrollments,
                         ClassAccess access, AiClient ai) {
        this.students = students; this.classes = classes; this.enrollments = enrollments;
        this.access = access; this.ai = ai;
    }
    public record StudentView(long id, String studentCode, String fullName) {}
    public record ClassView(long id, String classCode, String name) {
        /** Class code alone is not unique, so the audit log shows the subject too. */
        String label() { return classCode + " - " + name; }
    }
    public record PageView<T>(List<T> items, int page, int size, long totalElements) {}
    static StudentView view(Student student) { return new StudentView(student.id, student.studentCode, student.fullName); }
    static ClassView view(SchoolClass item) { return new ClassView(item.id, item.classCode, item.name); }
    private Student student(long id) { return students.findById(id).orElseThrow(() -> missing("Student")); }
    private SchoolClass schoolClass(long id) { return classes.findById(id).orElseThrow(() -> missing("Class")); }
    private static ResponseStatusException missing(String type) { return new ResponseStatusException(HttpStatus.NOT_FOUND, type + " not found"); }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT, reason); }
    static PageRequest page(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size");
        return PageRequest.of(page, size, Sort.by("id"));
    }
    @Transactional(readOnly = true)
    public PageView<StudentView> students(int page, int size) {
        var result = students.findAll(page(page, size));
        return new PageView<>(result.map(SchoolService::view).getContent(), page, size, result.getTotalElements());
    }
    @Transactional(readOnly = true) public StudentView getStudent(long id) { return view(student(id)); }
    public StudentView addStudent(String code, String name) {
        String canonical = code.toUpperCase(Locale.ROOT);
        if (canonical.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reserved student code");
        }
        return view(students.saveAndFlush(new Student(canonical, name.strip())));
    }
    public StudentView updateStudent(long id, String name) {
        var item = student(id); item.fullName = name.strip(); return view(students.saveAndFlush(item));
    }
    /** Face data goes with the student, so a reused code can never match the previous person. */
    public void deleteStudent(long id) {
        var item = student(id);
        if (enrollments.existsByStudentId(id)) throw conflict("Hãy bỏ sinh viên khỏi các lớp trước khi xóa");
        try {
            students.delete(item); students.flush();
        } catch (DataIntegrityViolationException error) {
            throw conflict("Sinh viên đã có lịch sử điểm danh nên không thể xóa. Bạn vẫn có thể xóa riêng dữ liệu khuôn mặt.");
        }
        // Last step: if the AI service fails, the exception rolls the deletion back.
        ai.deleteRegistration(item.studentCode);
    }
    @Transactional(readOnly = true)
    public PageView<ClassView> classes(int page, int size, Long teacherId) {
        var result = teacherId == null ? classes.findAll(page(page, size)) : classes.findByTeacher(teacherId, page(page, size));
        return new PageView<>(result.map(SchoolService::view).getContent(), page, size, result.getTotalElements());
    }
    @Transactional(readOnly = true) public ClassView getClass(long id) { return view(schoolClass(id)); }
    /** A teacher who creates a class is assigned to it; teacherId is null for admins. */
    public ClassView addClass(String code, String name, Long teacherId) {
        var item = saveClass(new SchoolClass(code.toUpperCase(Locale.ROOT), name.strip()));
        if (teacherId != null) access.assign(item.id, teacherId);
        return view(item);
    }
    public ClassView updateClass(long id, String name) {
        var item = schoolClass(id); item.name = name.strip(); return view(saveClass(item));
    }
    /** A class code may repeat, but only once per subject. */
    private SchoolClass saveClass(SchoolClass item) {
        try {
            return classes.saveAndFlush(item);
        } catch (DataIntegrityViolationException error) {
            throw conflict("Lớp " + item.classCode + " đã có môn \"" + item.name + "\"");
        }
    }
    public void deleteClass(long id) {
        var item = schoolClass(id);
        if (enrollments.existsByClassId(id)) throw conflict("Hãy bỏ hết sinh viên khỏi lớp trước khi xóa");
        try {
            classes.delete(item); classes.flush();
        } catch (DataIntegrityViolationException error) {
            throw conflict("Lớp đã có phiên điểm danh nên không thể xóa.");
        }
    }
    public void enroll(long classId, long studentId) {
        schoolClass(classId); student(studentId);
        if (enrollments.findByClassIdAndStudentId(classId, studentId).isEmpty()) {
            enrollments.saveAndFlush(new Enrollment(classId, studentId));
        }
    }
    public void unenroll(long classId, long studentId) {
        schoolClass(classId); student(studentId);
        enrollments.findByClassIdAndStudentId(classId, studentId).ifPresent(enrollments::delete);
        enrollments.flush();
    }
    @Transactional(readOnly = true)
    public PageView<StudentView> members(long classId, int page, int size) {
        schoolClass(classId);
        var result = enrollments.findByClassId(classId, page(page, size));
        var ids = result.getContent().stream().map(item -> item.studentId).toList();
        Map<Long, Student> indexed = students.findAllById(ids).stream().collect(Collectors.toMap(item -> item.id, item -> item));
        return new PageView<>(ids.stream().map(id -> view(indexed.get(id))).toList(), page, size, result.getTotalElements());
    }
}
