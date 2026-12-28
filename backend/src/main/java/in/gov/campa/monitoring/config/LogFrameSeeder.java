package in.gov.campa.monitoring.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.service.LogFrameService;

/** Loads the M&E framework log frames into the designer on first start, only when app.bootstrap.sample-logframes is on. */
@Component
@Order(20)
public class LogFrameSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(LogFrameSeeder.class);
    private final LogFrameService service;
    private final AppProperties props;

    public LogFrameSeeder(LogFrameService service, AppProperties props) {
        this.service = service;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (props.bootstrap() == null || !props.bootstrap().sampleLogframes()) return;
        int n = service.seed();
        if (n > 0) log.info("Seeded {} log frames from the M&E framework", n);
    }
}
