package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;

public interface UserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByUsernameIgnoreCase(String username);

    List<AppUser> findByFacilitatorIdOrderByRoleAscFullNameAsc(Long facilitatorId);

    List<AppUser> findByTeamLeadIdOrderByFullNameAsc(Long teamLeadId);

    List<AppUser> findByRoleOrderByFullNameAsc(Role role);

    List<AppUser> findByRoleInAndActiveTrue(List<Role> roles);

    List<AppUser> findByRoleAndStateNameIgnoreCaseAndActiveTrue(Role role, String stateName);

    long countByRole(Role role);

    Optional<AppUser> findFirstByAadhaarHash(String aadhaarHash);

    List<AppUser> findByFacilitatorId(Long facilitatorId);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update AppUser u set u.facilitator = ?2 where u.facilitator.id = ?1")
    int replaceFacilitator(Long oldFacilitatorId, AppUser newFacilitator);
}