package in.gov.campa.monitoring.config;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.LocationService;
import in.gov.campa.monitoring.service.LogFrameService;

/**
 * Loads reference masters on first start: the PARIVESH State -> Circle -> Division snapshot, the CAMPA activity tree,
 * and activity-specific log frames (published and linked to their activities by name).
 */
@Component
@Order(25)
public class MasterSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(MasterSeeder.class);

    private final LocationService locations;
    private final ActivityTreeService tree;
    private final LogFrameService logframes;
    private final ObjectMapper mapper;
    private final AppProperties props;

    public MasterSeeder(LocationService locations, ActivityTreeService tree, LogFrameService logframes, ObjectMapper mapper,
            AppProperties props) {
        this.locations = locations;
        this.tree = tree;
        this.logframes = logframes;
        this.mapper = mapper;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (locations.stateCount() == 0) log.info("Seeded {} states with circles and divisions", locations.seed(read("seed/campa-hierarchy.json")));
        if (tree.activityCount() == 0) log.info("Seeded {} CAMPA activities", tree.seed(read("seed/campa-activity-tree.json")));
        if (props.bootstrap() == null || !props.bootstrap().sampleLogframes()) return;
        int created = 0;
        for (JsonNode lf : read("seed/activity-logframes.json").path("logframes")) {
            Long id = logframes.seedPublished(lf.path("code").asText(), lf.path("name").asText(), lf.path("category").asText(null),
                    "Activity log frame - " + lf.path("name").asText(), lf.path("definition"));
            if (id == null) continue;
            Set<String> names = new LinkedHashSet<>();
            lf.path("bindNames").forEach(n -> names.add(n.asText()));
            int linked = tree.bindByName(id, names, null);
            log.info("Activity log frame {} published and linked to {} activities", lf.path("code").asText(), linked);
            created++;
        }
        if (created > 0) log.info("Seeded {} activity log frames", created);
    }

    private JsonNode read(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return mapper.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read " + path, e);
        }
    }
}
