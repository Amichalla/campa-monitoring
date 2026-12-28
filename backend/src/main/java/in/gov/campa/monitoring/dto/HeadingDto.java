package in.gov.campa.monitoring.dto;

public record HeadingDto(Long id, Long parentId, String level, Integer category, String name, boolean kmlFlag, boolean speciesFlag,
        boolean areaFlag, boolean caSiteFlag, long activityCount, long linkedCount) {
}

