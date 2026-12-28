package in.gov.campa.monitoring.serviceImpl.apo;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ActivityTypeOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.Option;
import in.gov.campa.monitoring.dto.apo.ApoDtos.Placement;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SubActivityOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.WorkTypeOption;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ClassificationNormalizer;
import in.gov.campa.monitoring.serviceImpl.apo.engine.FilterPipeline.ObservedClassification;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Classification masters. Writes are idempotent {@code INSERT .. ON DUPLICATE KEY UPDATE} statements so concurrent
 * state synchronisations discovering the same value never fail or duplicate.
 */
@Service
@RequiredArgsConstructor
public class ClassificationServiceImpl implements ClassificationService {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;

    @Override
    public List<Option> activities() {
        return jdbc.query("select id, name from activity_master where active = true order by id",
                (rs, i) -> new Option(rs.getInt(1), rs.getString(2)));
    }

    @Override
    public List<SubActivityOption> subActivities(Collection<Integer> activityIds) {
        if (activityIds == null || activityIds.isEmpty()) {
            return jdbc.query("select id, activity_id, name from sub_activity_master where active = true order by activity_id, id",
                    (rs, i) -> new SubActivityOption(rs.getInt(1), rs.getInt(2), rs.getString(3)));
        }
        return jdbc.query("select id, activity_id, name from sub_activity_master where active = true and activity_id in (:a)"
                + " order by activity_id, id", new MapSqlParameterSource("a", activityIds),
                (rs, i) -> new SubActivityOption(rs.getInt(1), rs.getInt(2), rs.getString(3)));
    }

    @Override
    public List<WorkTypeOption> workTypes(Collection<Integer> subActivityIds) {
        Map<Integer, String> names = new TreeMap<>();
        Map<Integer, Set<Integer>> subs = new TreeMap<>();
        String sql = "select w.id, w.name, p.sub_activity_id from work_type_master w join sub_activity_work_types p on p.work_type_id = w.id"
                + " where w.active = true and w.id <> 0" + (subActivityIds == null || subActivityIds.isEmpty() ? "" : " and p.sub_activity_id in (:s)");
        jdbc.query(sql, new MapSqlParameterSource("s", subActivityIds), rs -> {
            names.put(rs.getInt(1), rs.getString(2));
            subs.computeIfAbsent(rs.getInt(1), k -> new TreeSet<>()).add(rs.getInt(3));
        });
        List<WorkTypeOption> out = new ArrayList<>();
        names.forEach((id, name) -> out.add(new WorkTypeOption(id, name, List.copyOf(subs.get(id)))));
        return out;
    }

    @Override
    public List<ActivityTypeOption> activityTypes(Collection<Integer> subActivityIds, Collection<Integer> workTypeIds) {
        StringBuilder sql = new StringBuilder("select t.id, t.name, pl.sub_activity_id, pl.work_type_id from activity_type_master t"
                + " join activity_type_placements pl on pl.activity_type_id = t.id where t.active = true");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (subActivityIds != null && !subActivityIds.isEmpty()) {
            sql.append(" and pl.sub_activity_id in (:s)");
            p.addValue("s", subActivityIds);
        }
        if (workTypeIds != null && !workTypeIds.isEmpty()) {
            // work type 0 placements apply to every work type of the sub-activity
            List<Integer> wts = new ArrayList<>(workTypeIds);
            wts.add(0);
            sql.append(" and pl.work_type_id in (:w)");
            p.addValue("w", wts);
        }
        sql.append(" order by t.name, pl.sub_activity_id, pl.work_type_id");
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, List<Placement>> placements = new HashMap<>();
        jdbc.query(sql.toString(), p, rs -> {
            long id = rs.getLong(1);
            names.put(id, rs.getString(2));
            placements.computeIfAbsent(id, k -> new ArrayList<>()).add(new Placement(rs.getInt(3), rs.getInt(4)));
        });
        List<ActivityTypeOption> out = new ArrayList<>();
        names.forEach((id, name) -> out.add(new ActivityTypeOption(id, name, placements.get(id))));
        return out;
    }

    @Override
    public Names names() {
        Map<Integer, String> a = new HashMap<>(), s = new HashMap<>(), w = new HashMap<>();
        Map<Long, String> t = new HashMap<>();
        jdbc.query("select id, name from activity_master", rs -> { a.put(rs.getInt(1), rs.getString(2)); });
        jdbc.query("select id, name from sub_activity_master", rs -> { s.put(rs.getInt(1), rs.getString(2)); });
        jdbc.query("select id, name from work_type_master", rs -> { w.put(rs.getInt(1), rs.getString(2)); });
        jdbc.query("select id, name from activity_type_master", rs -> { t.put(rs.getLong(1), rs.getString(2)); });
        return new Names(a, s, w, t);
    }

    @Override
    public Map<String, Long> activityTypeIdsByNormalizedName() {
        Map<String, Long> m = new HashMap<>();
        jdbc.query("select normalized_name, id from activity_type_master", rs -> { m.put(rs.getString(1), rs.getLong(2)); });
        return m;
    }

    @Override
    public boolean isValidCombination(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId) {
        return subActivityId != null && structure(List.of(subActivityId)).isValid(activityId, subActivityId, workTypeId, activityTypeId);
    }

    @Override
    public Structure structure(Collection<Integer> subActivityIds) {
        Map<Integer, Integer> parent = new HashMap<>();
        Set<Long> pairs = new HashSet<>();
        Map<Long, Set<Long>> placements = new HashMap<>();
        if (subActivityIds == null || subActivityIds.isEmpty()) return new Structure(parent, pairs, placements);
        MapSqlParameterSource p = new MapSqlParameterSource("s", new HashSet<>(subActivityIds));
        jdbc.query("select id, activity_id from sub_activity_master where id in (:s)", p,
                rs -> { parent.put(rs.getInt(1), rs.getInt(2)); });
        jdbc.query("select sub_activity_id, work_type_id from sub_activity_work_types where sub_activity_id in (:s)", p,
                rs -> { pairs.add(Structure.pair(rs.getInt(1), rs.getInt(2))); });
        jdbc.query("select activity_type_id, sub_activity_id, work_type_id from activity_type_placements where sub_activity_id in (:s)", p,
                rs -> { placements.computeIfAbsent(Structure.pair(rs.getInt(2), rs.getInt(3)), k -> new HashSet<>()).add(rs.getLong(1)); });
        return new Structure(parent, pairs, placements);
    }

    // ------------------------------------------------------------------ writes

    @Transactional
    @Override
    public int importTree(InputStream in) throws IOException {
        JsonNode tree = mapper.readTree(in);
        for (JsonNode h : tree.path("headings")) upsertActivity(h.path("id").asInt(), h.path("heading").asText(), MasterSource.TREE);
        for (JsonNode s : tree.path("subActivities"))
            upsertSub(s.path("id").asInt(), s.path("parent_id").asInt(), s.path("heading").asText(), MasterSource.TREE);
        for (JsonNode w : tree.path("workTypes")) upsertWorkType(w.path("id").asInt(), w.path("name").asText(), MasterSource.TREE);
        Map<String, String> typeNames = new LinkedHashMap<>();
        for (JsonNode a : tree.path("activities")) {
            String clean = ClassificationNormalizer.clean(a.path("heading").asText());
            if (!clean.isEmpty()) typeNames.putIfAbsent(ClassificationNormalizer.normalize(clean), clean);
        }
        upsertActivityTypes(typeNames, MasterSource.TREE);
        Map<String, Long> ids = activityTypeIdsByNormalizedName();
        int placed = 0;
        for (JsonNode a : tree.path("activities")) {
            Long typeId = ids.get(ClassificationNormalizer.normalize(a.path("heading").asText()));
            if (typeId == null || !a.hasNonNull("parent_id")) continue;
            int sub = a.path("parent_id").asInt();
            int wt = a.path("work_type").asInt(0);
            if (wt != 0) upsertPair(sub, wt, MasterSource.TREE);
            placed += upsertPlacement(typeId, sub, wt, a.path("id").canConvertToLong() ? a.path("id").asLong() : null, MasterSource.TREE);
        }
        return placed;
    }

    @Transactional
    @Override
    public int registerObserved(Collection<ObservedClassification> observed, MasterSource source) {
        if (observed == null || observed.isEmpty()) return 0;
        Map<String, String> typeNames = new LinkedHashMap<>();
        for (ObservedClassification o : observed) {
            if (o.activityId() != null) upsertActivity(o.activityId(), o.activityName(), source);
            if (o.subActivityId() != null && o.activityId() != null) upsertSub(o.subActivityId(), o.activityId(), o.subActivityName(), source);
            if (o.workTypeId() != null) {
                upsertWorkType(o.workTypeId(), o.workTypeName(), source);
                if (o.subActivityId() != null && o.workTypeId() != 0) upsertPair(o.subActivityId(), o.workTypeId(), source);
            }
            String clean = ClassificationNormalizer.clean(o.activityTypeName());
            if (!clean.isEmpty()) typeNames.putIfAbsent(ClassificationNormalizer.normalize(clean), clean);
        }
        upsertActivityTypes(typeNames, source);
        Map<String, Long> ids = activityTypeIdsByNormalizedName();
        int placed = 0;
        for (ObservedClassification o : observed) {
            Long typeId = ids.get(ClassificationNormalizer.normalize(o.activityTypeName()));
            if (typeId == null || o.subActivityId() == null || o.workTypeId() == null) continue;
            placed += upsertPlacement(typeId, o.subActivityId(), o.workTypeId(), null, source);
        }
        return placed;
    }

    private void upsertActivity(int id, String name, MasterSource source) {
        jdbc.update("insert into activity_master (id, name, source, active, created_at) values (:id, :n, :s, true, :t)"
                + " on duplicate key update id = id", params().addValue("id", id).addValue("n", label(name, id, 200))
                .addValue("s", source.name()));
    }

    private void upsertSub(int id, int activityId, String name, MasterSource source) {
        jdbc.update("insert into sub_activity_master (id, activity_id, name, source, active, created_at) values (:id, :a, :n, :s, true, :t)"
                + " on duplicate key update id = id", params().addValue("id", id).addValue("a", activityId)
                .addValue("n", label(name, id, 300)).addValue("s", source.name()));
    }

    private void upsertWorkType(int id, String name, MasterSource source) {
        jdbc.update("insert into work_type_master (id, name, source, active, created_at) values (:id, :n, :s, true, :t)"
                + " on duplicate key update id = id", params().addValue("id", id).addValue("n", label(name, id, 300))
                .addValue("s", source.name()));
    }

    private void upsertPair(int sub, int wt, MasterSource source) {
        jdbc.update("insert into sub_activity_work_types (sub_activity_id, work_type_id, source, created_at) values (:s, :w, :src, :t)"
                + " on duplicate key update sub_activity_id = sub_activity_id",
                params().addValue("s", sub).addValue("w", wt).addValue("src", source.name()));
    }

    private void upsertActivityTypes(Map<String, String> byNormalized, MasterSource source) {
        if (byNormalized.isEmpty()) return;
        Map<String, Long> existing = activityTypeIdsByNormalizedName();
        List<MapSqlParameterSource> batch = new ArrayList<>();
        byNormalized.forEach((norm, clean) -> {
            if (!existing.containsKey(norm)) {
                batch.add(params().addValue("n", cut(clean, 500)).addValue("nn", cut(norm, 500)).addValue("s", source.name()));
            }
        });
        if (batch.isEmpty()) return;
        jdbc.batchUpdate("insert into activity_type_master (name, normalized_name, source, active, created_at) values (:n, :nn, :s, true, :t)"
                + " on duplicate key update normalized_name = normalized_name", batch.toArray(MapSqlParameterSource[]::new));
    }

    private int upsertPlacement(long typeId, int sub, int wt, Long pariveshId, MasterSource source) {
        int n = jdbc.update("insert into activity_type_placements (activity_type_id, sub_activity_id, work_type_id, parivesh_activity_id,"
                + " source, created_at) values (:a, :s, :w, :p, :src, :t) on duplicate key update activity_type_id = activity_type_id",
                params().addValue("a", typeId).addValue("s", sub).addValue("w", wt).addValue("p", pariveshId)
                        .addValue("src", source.name()));
        return n == 1 ? 1 : 0;
    }

    private static MapSqlParameterSource params() {
        return new MapSqlParameterSource("t", ApoTime.nowTs());
    }

    private static String label(String name, int id, int max) {
        String c = ClassificationNormalizer.clean(name);
        return cut(c.isEmpty() ? "#" + id : c, max);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
