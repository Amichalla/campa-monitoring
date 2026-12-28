package in.gov.campa.monitoring.service.apo;

import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyView;
import in.gov.campa.monitoring.serviceImpl.apo.engine.PackagePolicySet;

/** Immutable, versioned package-year policies (Package 1 / Package 2 age ranges per work category). */
public interface PackagePolicyService {

    PolicyView current();

    List<PolicyView> history();

    PolicyView create(PolicyRequest request, Long actorId);

    long currentVersionId();

    PackagePolicySet policySet(long policyVersionId);

    /** Creates policy version 1 from the business defaults when no version exists. */
    void ensureDefaults();
}
