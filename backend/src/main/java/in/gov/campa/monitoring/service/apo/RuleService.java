package in.gov.campa.monitoring.service.apo;

import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRetireRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewResponse;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ReferenceMappingView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleChangeResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupSummary;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleVersionView;
import in.gov.campa.monitoring.serviceImpl.apo.engine.RuleSnapshot;

/**
 * Administrator-configured activity filtering rules. Every change creates one immutable rule version; combinations and
 * exclusions are validity intervals over versions, so any historical rule set can be reproduced.
 */
public interface RuleService {

    List<RuleGroupSummary> groups();

    RuleGroupView group(Long id);

    RuleChangeResult create(RuleGroupRequest request, Long actorId);

    RuleChangeResult update(Long id, RuleGroupRequest request, Long actorId);

    RuleChangeResult activate(Long id, String reason, Long actorId);

    RuleChangeResult deactivate(Long id, String reason, Long actorId);

    PreviewResponse preview(PreviewRequest request);

    PageView<RuleVersionView> versions(Long ruleGroupId, int page, int size);

    long currentVersionId();

    /** Inclusion + exclusion rules valid at the version, for the in-memory sync filter. */
    RuleSnapshot snapshot(long ruleVersionId);

    List<ExclusionView> exclusions(boolean includeRetired);

    ExclusionView addExclusion(ExclusionRequest request, Long actorId);

    ExclusionView retireExclusion(Long id, ExclusionRetireRequest request, Long actorId);

    List<ReferenceMappingView> referenceMappings();

    /** Creates a rule group from a resolved reference mapping (explicit administrator action). */
    RuleChangeResult applyReferenceMapping(String referenceCode, Long actorId);
}
