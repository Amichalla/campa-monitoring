package in.gov.campa.monitoring.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.repository.UserRepository;

/** Creates dummy National, State and Division accounts for testing. Does nothing unless DEMO_PASSWORD is set. */
@Component
public class DummyAccountSeeder implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String password;

    public DummyAccountSeeder(UserRepository users, PasswordEncoder encoder, @Value("${DEMO_PASSWORD:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password.isBlank()) return;
        create("national.demo", "Demo National Authority", Role.NATIONAL_ADMIN, null, null);
        create("state.demo", "Demo State Authority (Uttarakhand)", Role.STATE_REVIEWER, "Uttarakhand", null);
        create("division.demo", "Demo DFO (Chakrata)", Role.DFO, "Uttarakhand", "Chakrata Division");
    }

    private void create(String username, String fullName, Role role, String state, String division) {
        if (users.findByUsernameIgnoreCase(username).isPresent()) return;
        AppUser u = new AppUser();
        u.setUsername(username);
        u.setFullName(fullName);
        u.setRole(role);
        u.setStateName(state);
        u.setDivisionName(division);
        u.setPasswordHash(encoder.encode(password));
        users.save(u);
    }
}
