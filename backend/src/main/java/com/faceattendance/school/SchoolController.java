package com.faceattendance.school;

import com.faceattendance.admin.AuditLog;
import com.faceattendance.attendance.AiClient;
import com.faceattendance.auth.ClassAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api")
public class SchoolController {
    private final SchoolService service;
    private final AiClient aiClient;
    private final ClassAccess access;
    private final AuditLog audit;
    public SchoolController(SchoolService service, AiClient aiClient, ClassAccess access, AuditLog audit) {
        this.audit = audit;
        this.access = access;
        this.service = service;
        this.aiClient = aiClient;
    }
    public record StudentInput(@NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,49}") String studentCode,
                               @NotBlank @Size(max = 150) String fullName) {}
    public record ClassInput(@NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,49}") String classCode,
                             @NotBlank @Size(max = 150) String name) {}
    public record StudentUpdate(@NotBlank @Size(max = 150) String fullName) {}
    public record ClassUpdate(@NotBlank @Size(max = 150) String name) {}
    public record FaceRegisterInput(
            @NotNull Boolean consent,
            @NotEmpty @Size(max = 25) List<AiClient.@NotNull RegisterImage> images,
            @Pattern(regexp = "camera|upload") String source) {}

    @GetMapping("/students") public SchoolService.PageView<SchoolService.StudentView> students(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) { return service.students(page, size); }
    @GetMapping("/students/registered-faces")
    public List<String> registeredFaces() {
        return aiClient.listRegistered();
    }
    @GetMapping("/students/{id}") public SchoolService.StudentView student(@PathVariable long id) { return service.getStudent(id); }
    @PostMapping("/students") @ResponseStatus(HttpStatus.CREATED)
    public SchoolService.StudentView addStudent(@Valid @RequestBody StudentInput input, @AuthenticationPrincipal Jwt jwt) {
        var student = service.addStudent(input.studentCode(), input.fullName());
        audit.add(jwt.getSubject(), "STUDENT_CREATE", student.studentCode());
        return student;
    }
    @PostMapping("/students/{id}/register-face")
    public AiClient.RegisterResult registerFace(@PathVariable long id, @Valid @RequestBody FaceRegisterInput input,
            @AuthenticationPrincipal Jwt jwt) {
        if (!Boolean.TRUE.equals(input.consent())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Participant consent is required");
        }
        String source = input.source() == null ? "camera" : input.source();
        if (source.equals("camera") && input.images().size() < 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đăng ký bằng camera cần 15-25 ảnh");
        }
        var student = service.getStudent(id);
        var result = aiClient.register(student.studentCode(), input.consent(), input.images(), source);
        audit.add(jwt.getSubject(), "FACE_REGISTER", student.studentCode());
        return result;
    }
    @PutMapping("/students/{id}") public SchoolService.StudentView updateStudent(@PathVariable long id, @Valid @RequestBody StudentUpdate input, @AuthenticationPrincipal Jwt jwt) {
        var student = service.updateStudent(id, input.fullName());
        audit.add(jwt.getSubject(), "STUDENT_UPDATE", student.studentCode());
        return student;
    }
    @DeleteMapping("/students/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStudent(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        String code = service.getStudent(id).studentCode();
        service.deleteStudent(id);
        audit.add(jwt.getSubject(), "STUDENT_DELETE", code);
    }
    @DeleteMapping("/students/{id}/face") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFace(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        String code = service.getStudent(id).studentCode();
        aiClient.deleteRegistration(code);
        audit.add(jwt.getSubject(), "FACE_DELETE", code);
    }

    @GetMapping("/classes") public SchoolService.PageView<SchoolService.ClassView> classes(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, @AuthenticationPrincipal Jwt jwt) {
        return service.classes(page, size, access.teacherScope(jwt.getSubject()));
    }
    @GetMapping("/classes/{id}") public SchoolService.ClassView schoolClass(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(id, jwt.getSubject());
        return service.getClass(id);
    }
    @PostMapping("/classes") @ResponseStatus(HttpStatus.CREATED)
    public SchoolService.ClassView addClass(@Valid @RequestBody ClassInput input, @AuthenticationPrincipal Jwt jwt) {
        var created = service.addClass(input.classCode(), input.name(), access.teacherScope(jwt.getSubject()));
        audit.add(jwt.getSubject(), "CLASS_CREATE", created.label());
        return created;
    }
    @PutMapping("/classes/{id}") public SchoolService.ClassView updateClass(@PathVariable long id, @Valid @RequestBody ClassUpdate input, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(id, jwt.getSubject());
        var updated = service.updateClass(id, input.name());
        audit.add(jwt.getSubject(), "CLASS_UPDATE", updated.label());
        return updated;
    }
    @DeleteMapping("/classes/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteClass(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(id, jwt.getSubject());
        String label = service.getClass(id).label();
        service.deleteClass(id);
        audit.add(jwt.getSubject(), "CLASS_DELETE", label);
    }

    @GetMapping("/classes/{classId}/teachers")
    public List<ClassAccess.ClassTeacher> classTeachers(@PathVariable long classId, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(classId, jwt.getSubject());
        return access.teachers(classId);
    }
    @PutMapping("/classes/{classId}/teachers/{userId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assignTeacher(@PathVariable long classId, @PathVariable long userId, @AuthenticationPrincipal Jwt jwt) {
        access.assign(classId, userId);
        audit.add(jwt.getSubject(), "TEACHER_ASSIGN", teacherName(classId, userId) + " → " + service.getClass(classId).label());
    }
    @DeleteMapping("/classes/{classId}/teachers/{userId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unassignTeacher(@PathVariable long classId, @PathVariable long userId, @AuthenticationPrincipal Jwt jwt) {
        String detail = teacherName(classId, userId) + " khỏi " + service.getClass(classId).label();
        access.unassign(classId, userId);
        audit.add(jwt.getSubject(), "TEACHER_UNASSIGN", detail);
    }
    private String teacherName(long classId, long userId) {
        return access.teachers(classId).stream().filter(t -> t.id() == userId)
                .map(ClassAccess.ClassTeacher::username).findFirst().orElse("#" + userId);
    }

    @GetMapping("/classes/{classId}/students") public SchoolService.PageView<SchoolService.StudentView> members(
            @PathVariable long classId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(classId, jwt.getSubject());
        return service.members(classId, page, size);
    }
    @PutMapping("/classes/{classId}/students/{studentId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void enroll(@PathVariable long classId, @PathVariable long studentId, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(classId, jwt.getSubject());
        service.enroll(classId, studentId);
        audit.add(jwt.getSubject(), "ENROLL", service.getStudent(studentId).studentCode() + " → " + service.getClass(classId).label());
    }
    @DeleteMapping("/classes/{classId}/students/{studentId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unenroll(@PathVariable long classId, @PathVariable long studentId, @AuthenticationPrincipal Jwt jwt) {
        access.requireClass(classId, jwt.getSubject());
        service.unenroll(classId, studentId);
        audit.add(jwt.getSubject(), "UNENROLL", service.getStudent(studentId).studentCode() + " khỏi " + service.getClass(classId).label());
    }
}
