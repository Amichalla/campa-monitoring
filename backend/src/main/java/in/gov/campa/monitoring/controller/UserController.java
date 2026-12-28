package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.UserDto;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.UserService;

/** REST controller for User operations. */
@RestController
@RequestMapping("/api/users")
public class UserController {
    private final UserService service;
    private final CurrentUser current;
    /** Creates the User controller and initializes its dependencies. */

    public UserController(UserService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    /** Handles the list operation. */
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<UserDto>>> list() {
        try {
            return ApiResponse.ok(service.visibleUsers(current.get()).stream().map(UserDto::of).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.list", ex);
        }
    }

    /** Handles the roles operation. */
    @GetMapping("/roles")
    public ResponseEntity<ApiResponse<Map<String, Object>>> roles() {
        try {
            var me = current.get();
            return ApiResponse.ok(Map.of(
                    "all", Arrays.stream(Role.values()).map(r -> Map.of("value", r.name(), "label", r.getLabel())).toList(),
                    "creatable", service.creatableRoles(me).stream()
                            .map(r -> Map.of("value", r.name(), "label", r.getLabel())).toList()));
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.roles", ex);
        }
    }

    /** Handles the facilitators operation. */
    @GetMapping("/facilitators")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<UserDto>>> facilitators() {
        try {
            return ApiResponse.ok(service.visibleUsers(current.get()).stream()
                    .filter(u -> u.getRole() == Role.FACILITATOR).map(UserDto::of).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.facilitators", ex);
        }
    }

    /** Handles the create operation. */
    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<UserDto>> create(@RequestBody UserService.CreateUserRequest req) {
        try {
            return ApiResponse.ok(UserDto.of(service.create(current.get(), req)));
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.create", ex);
        }
    }

    /** Deletes a team account without monitoring records. */
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        service.delete(current.get(), id);
    }

    /** Handles the update operation. */
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<UserDto>> update(@PathVariable Long id, @RequestBody UserService.UpdateUserRequest req) {
        try {
            return ApiResponse.ok(UserDto.of(service.update(current.get(), id, req)));
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.update", ex);
        }
    }

    public record RoleChange(Role role) {}

    /** Handles the change role operation. */
    @PutMapping("/{id}/role")
    @Transactional
    public ResponseEntity<ApiResponse<UserDto>> changeRole(@PathVariable Long id, @RequestBody RoleChange req) {
        try {
            return ApiResponse.ok(UserDto.of(service.changeRole(current.get(), id, req.role())));
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.changeRole", ex);
        }
    }

    public record TeamLeadAssignment(Long teamLeadId) {}

    /** Handles the assign team lead operation. */
    @PutMapping("/{id}/team-lead")
    @Transactional
    public ResponseEntity<ApiResponse<UserDto>> assignTeamLead(@PathVariable Long id, @RequestBody TeamLeadAssignment req) {
        try {
            return ApiResponse.ok(UserDto.of(service.assignTeamLead(current.get(), id, req.teamLeadId())));
        } catch (Exception ex) {
            return ApiResponse.fail("UserController.assignTeamLead", ex);
        }
    }
}
