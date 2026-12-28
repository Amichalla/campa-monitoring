package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.dto.CircleDto;
import in.gov.campa.monitoring.dto.DivisionDto;
import in.gov.campa.monitoring.dto.StateDto;
import in.gov.campa.monitoring.dto.SyncResultDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.MasterCircle;
import in.gov.campa.monitoring.jpa.MasterDivision;
import in.gov.campa.monitoring.jpa.MasterState;
import in.gov.campa.monitoring.repository.MasterCircleRepository;
import in.gov.campa.monitoring.repository.MasterDivisionRepository;
import in.gov.campa.monitoring.repository.MasterStateRepository;
import in.gov.campa.monitoring.service.LocationService;

/**
 * State -> Circle -> Division hierarchy. Served from the database (seeded from the bundled PARIVESH snapshot);
 * a state / circle without rows is fetched live from PARIVESH on first use, and National can refresh on demand.
 */
@Service
public class LocationServiceImpl implements LocationService {
    private static final Logger log = LoggerFactory.getLogger(LocationServiceImpl.class);

    private final MasterStateRepository states;
    private final MasterCircleRepository circles;
    private final MasterDivisionRepository divisions;
    private final PariveshMasterClient parivesh;

    public LocationServiceImpl(MasterStateRepository states, MasterCircleRepository circles, MasterDivisionRepository divisions,
            PariveshMasterClient parivesh) {
        this.states = states;
        this.circles = circles;
        this.divisions = divisions;
        this.parivesh = parivesh;
    }

    @Transactional(readOnly = true)
    @Override
    public List<StateDto> states() {
        return states.findByActiveTrueOrderByNameAsc().stream().map(LocationServiceImpl::dto).toList();
    }

    @Transactional
    @Override
    public List<CircleDto> circles(Integer stateId) {
        requireState(stateId);
        if (circles.countByStateId(stateId) == 0) {
            try {
                upsertCircles(stateId, parivesh.circles(stateId));
            } catch (IllegalStateException e) {
                log.warn("Circles for state {} unavailable: {}", stateId, e.getMessage());
            }
        }
        return circles.findByStateIdOrderByNameAsc(stateId).stream().map(LocationServiceImpl::dto).toList();
    }

    @Transactional
    @Override
    public List<DivisionDto> divisions(Integer stateId, Long circleId) {
        requireState(stateId);
        if (circleId == null) return divisions.findByStateIdOrderByNameAsc(stateId).stream().map(LocationServiceImpl::dto).toList();
        if (circles.findByStateIdAndCircleId(stateId, circleId).isEmpty()) throw ApiException.notFound("Circle");
        if (divisions.countByStateIdAndCircleId(stateId, circleId) == 0) {
            try {
                upsertDivisions(stateId, circleId, parivesh.divisions(stateId, circleId));
            } catch (IllegalStateException e) {
                log.warn("Divisions for circle {} unavailable: {}", circleId, e.getMessage());
            }
        }
        return divisions.findByStateIdAndCircleIdOrderByNameAsc(stateId, circleId).stream().map(LocationServiceImpl::dto).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public Map<Long, DivisionDto> divisionsById(Collection<Long> divIds) {
        Map<Long, DivisionDto> out = new HashMap<>();
        if (divIds.isEmpty()) return out;
        for (MasterDivision d : divisions.findByDivIdIn(divIds)) out.putIfAbsent(d.getDivId(), dto(d));
        return out;
    }

    @Transactional
    @Override
    public SyncResultDto sync(Integer stateId) {
        List<MasterState> targets = stateId == null ? states.findByActiveTrueOrderByNameAsc() : List.of(requireState(stateId));
        int[] n = { 0, 0 };
        int failed = 0;
        for (MasterState s : targets) {
            try {
                List<PariveshMasterClient.Circle> cs = parivesh.circles(s.getId());
                add(n, upsertCircles(s.getId(), cs));
                for (PariveshMasterClient.Circle c : cs) add(n, upsertDivisions(s.getId(), c.id(), parivesh.divisions(s.getId(), c.id())));
            } catch (IllegalStateException e) {
                failed++;
                log.warn("Hierarchy sync failed for {}: {}", s.getName(), e.getMessage());
            }
        }
        boolean live = failed < targets.size();
        return new SyncResultDto("HIERARCHY", live, n[0], n[1], live
                ? "Synced " + (targets.size() - failed) + " state(s) from PARIVESH" + (failed > 0 ? ", " + failed + " failed" : "")
                : "PARIVESH hierarchy API unavailable - existing data kept");
    }

    @Transactional
    @Override
    public int seed(JsonNode snapshot) {
        int n = 0;
        for (JsonNode s : snapshot) {
            int id = s.path("id").asInt();
            MasterState st = states.findById(id).orElseGet(MasterState::new);
            st.setId(id);
            st.setCode(s.path("code").asInt());
            st.setName(s.path("name").asText());
            st.setAbbr(s.path("abbr").asText(null));
            st.setCensusCode(s.path("censusCode").asText(null));
            st.setRegionName(s.path("region").asText(null));
            st.setType(s.path("type").asText("S"));
            st.setActive(true);
            states.save(st);
            n++;
            for (JsonNode c : s.path("circles")) {
                long cid = c.path("id").asLong();
                upsertCircles(id, List.of(new PariveshMasterClient.Circle(cid, c.path("name").asText(), c.path("officeType").asText(null))));
                List<PariveshMasterClient.Division> ds = new java.util.ArrayList<>();
                for (JsonNode d : c.path("divisions"))
                    ds.add(new PariveshMasterClient.Division(d.path("id").asLong(), d.path("name").asText(), d.path("officeType").asText(null)));
                upsertDivisions(id, cid, ds);
            }
        }
        return n;
    }

    @Override
    public long stateCount() {
        return states.count();
    }

    private int[] upsertCircles(int stateId, List<PariveshMasterClient.Circle> list) {
        int[] r = { 0, 0 };
        for (PariveshMasterClient.Circle c : list) {
            if (c.id() == 0 || c.name().isBlank()) continue;
            MasterCircle e = circles.findByStateIdAndCircleId(stateId, c.id()).orElse(null);
            if (e == null) {
                e = new MasterCircle();
                e.setStateId(stateId);
                e.setCircleId(c.id());
                r[0]++;
            } else {
                r[1]++;
            }
            e.setName(c.name());
            e.setOfficeType(c.officeType());
            e.setSyncedAt(Instant.now());
            circles.save(e);
        }
        return r;
    }

    private int[] upsertDivisions(int stateId, long circleId, List<PariveshMasterClient.Division> list) {
        int[] r = { 0, 0 };
        for (PariveshMasterClient.Division d : list) {
            if (d.id() == 0 || d.name().isBlank()) continue;
            MasterDivision e = divisions.findByCircleIdAndDivId(circleId, d.id()).orElse(null);
            if (e == null) {
                e = new MasterDivision();
                e.setCircleId(circleId);
                e.setDivId(d.id());
                r[0]++;
            } else {
                r[1]++;
            }
            e.setStateId(stateId);
            e.setName(d.name());
            e.setOfficeType(d.officeType());
            e.setSyncedAt(Instant.now());
            divisions.save(e);
        }
        return r;
    }

    private MasterState requireState(Integer stateId) {
        if (stateId == null) throw ApiException.badRequest("stateId is required");
        return states.findById(stateId).filter(MasterState::isActive).orElseThrow(() -> ApiException.notFound("State"));
    }

    private static void add(int[] total, int[] r) {
        total[0] += r[0];
        total[1] += r[1];
    }

    public static StateDto dto(MasterState s) {
        return new StateDto(s.getId(), s.getCode(), s.getName(), s.getAbbr(), s.getCensusCode(), s.getRegionName(), s.getType());
    }

    public static CircleDto dto(MasterCircle c) {
        return new CircleDto(c.getCircleId(), c.getStateId(), c.getName(), c.getOfficeType());
    }

    public static DivisionDto dto(MasterDivision d) {
        return new DivisionDto(d.getDivId(), d.getCircleId(), d.getStateId(), d.getName(), d.getOfficeType());
    }
}
