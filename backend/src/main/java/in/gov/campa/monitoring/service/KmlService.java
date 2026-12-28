package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.KmlDoc;

/**
 * KML boundaries of APO work activities: downloads the files from PARIVESH DMS (same call the PARIVESH portal makes),
 * parses them, and finds every other activity / work whose boundary is the same or overlaps (area of overlap and %).
 * A division's KMLs are indexed in the background the first time one of its boundaries is opened.
 */
public interface KmlService {

    /**
     * One KML reference inside a work's activity list.
     */
    record DocRef(String uuid, String version, Long mappingId, String refId, String refType, String name, Long workId, Long activityId, String activityName) {
    }

    record WorkRef(Long workId, String workCode, String finYear, String stateName, String divisionName, String mainName, String majorheadName, String workTypeName, Long activityId, String activityName, String activityDescription, Double approvedPhysical, Double carriedOut, String unit, Double fundNational, Double utilisedFund) {
    }

    record Overlap(String uuid, String name, String kind, double overlapHa, double pctOfThis, double pctOfOther, Double otherAreaHa, JsonNode otherRings, List<List<List<double[]>>> intersection, List<WorkRef> works) {
    }

    record IndexProgress(Long divId, String divisionName, int total, int done, int failed, boolean running, Instant finishedAt) {
    }

    record Overlaps(List<Overlap> items, int checked, IndexProgress division, boolean complete) {
    }

    record KmlDetail(String uuid, String name, String version, String title, String status, String error, int placemarks, int vertices, Double areaHa, Double perimeterM, Double centroidLat, Double centroidLng, double[] bbox, JsonNode features, List<WorkRef> works, Overlaps overlaps, Instant fetchedAt) {
    }

    record WorkKml(Long workId, String workCode, String divisionName, String finYear, List<KmlDetail> docs, IndexProgress division) {
    }

    /**
     * Every KML of one work with parsed boundaries (used for the work page and the inspection's offline copy).
     */
    WorkKml forWork(Long workId, boolean withMoney);

    /**
     * One KML with everything PARIVESH shows for it plus overlaps with all indexed boundaries.
     */
    KmlDetail get(String uuid, Long workIdHint, boolean withMoney);

    Overlaps overlaps(String uuid, boolean withMoney);

    KmlDoc raw(String uuid);

    IndexProgress progressOf(Long divId);

    /**
     * Indexes (downloads + parses) every KML of every division of a State in the background.
     */
    int indexState(Integer stateId);

    Map<String, Object> stats();

    IndexProgress indexDivision(Integer stateId, Long divId);

    /**
     * Returns the stored doc, downloading and parsing it from PARIVESH when it is new (or failed long enough ago).
     */
    KmlDoc ensure(DocRef r, CampaWork w);

    void apply(KmlDoc d, byte[] bytes) throws Exception;

    Overlaps overlapsOf(KmlDoc d, boolean withMoney);

    /**
     * Works / activities that use this KML file (the uploading work plus any other work in the division reusing it).
     */
    List<WorkRef> worksOf(KmlDoc d, boolean withMoney);

    JsonNode activityWith(CampaWork w, String uuid);

    List<DocRef> refsOf(CampaWork w);

    KmlDetail detail(KmlDoc d, boolean withMoney, boolean withOverlaps);
}
