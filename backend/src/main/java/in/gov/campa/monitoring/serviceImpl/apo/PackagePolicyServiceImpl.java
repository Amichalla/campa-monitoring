package in.gov.campa.monitoring.serviceImpl.apo;

import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyRange;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.apo.PackagePolicyVersion;
import in.gov.campa.monitoring.jpa.apo.PackageYearPolicy;
import in.gov.campa.monitoring.repository.apo.PackagePolicyVersionRepository;
import in.gov.campa.monitoring.repository.apo.PackageYearPolicyRepository;
import in.gov.campa.monitoring.service.apo.PackagePolicyService;
import in.gov.campa.monitoring.serviceImpl.apo.engine.PackagePolicySet;
import in.gov.campa.monitoring.serviceImpl.apo.engine.PackagePolicySet.AgeRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PackagePolicyServiceImpl implements PackagePolicyService {
    private final PackagePolicyVersionRepository versions;
    private final PackageYearPolicyRepository ranges;

    @Override
    @Transactional(readOnly = true)
    public PolicyView current() {
        return versions.findTopByOrderByIdDesc().map(this::view).orElseThrow(() -> ApiException.notFound("Package policy"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PolicyView> history() {
        return versions.findAllByOrderByIdDesc().stream().map(this::view).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long currentVersionId() {
        return versions.findTopByOrderByIdDesc().map(PackagePolicyVersion::getId).orElse(0L);
    }

    @Override
    @Transactional(readOnly = true)
    public PackagePolicySet policySet(long policyVersionId) {
        return PackagePolicySet.of(load(policyVersionId).stream()
                .map(p -> new AgeRange(p.getWorkCategory(), p.getPackageType(), p.getAgeFrom(), p.getAgeTo())).toList());
    }

    @Override
    @Transactional
    public PolicyView create(PolicyRequest r, Long actorId) {
        List<AgeRange> list = r.ranges().stream()
                .map(p -> new AgeRange(p.workCategory(), p.packageType(), p.ageFrom(), p.ageTo())).toList();
        List<String> errors = PackagePolicySet.validate(list);
        if (!errors.isEmpty()) throw ApiException.badRequest("Invalid package policy: " + String.join("; ", errors));
        return view(save(list, r.description(), actorId));
    }

    @Override
    @Transactional
    public void ensureDefaults() {
        if (versions.count() == 0) {
            save(PackagePolicySet.defaults(), "Default policy: PLANTATION P1 years 1-3, P2 years 5/7/10; CIVIL_OTHER P1 years 1-2, P2 above 5 years", null);
        }
    }

    private PackagePolicyVersion save(List<AgeRange> list, String description, Long actorId) {
        PackagePolicyVersion v = new PackagePolicyVersion();
        v.setDescription(description);
        v.setCreatedBy(actorId);
        v = versions.saveAndFlush(v);
        for (AgeRange a : list) {
            PackageYearPolicy p = new PackageYearPolicy();
            p.setPolicyVersionId(v.getId());
            p.setWorkCategory(a.category());
            p.setPackageType(a.packageType());
            p.setAgeFrom(a.ageFrom());
            p.setAgeTo(a.ageTo());
            ranges.save(p);
        }
        ranges.flush();
        return v;
    }

    private List<PackageYearPolicy> load(long id) {
        return ranges.findByPolicyVersionIdOrderByWorkCategoryAscPackageTypeAscAgeFromAsc(id);
    }

    private PolicyView view(PackagePolicyVersion v) {
        return new PolicyView(v.getId(), v.getDescription(), v.getCreatedBy(), v.getCreatedAt(), load(v.getId()).stream()
                .map(p -> new PolicyRange(p.getWorkCategory(), p.getPackageType(), p.getAgeFrom(), p.getAgeTo())).toList());
    }
}
