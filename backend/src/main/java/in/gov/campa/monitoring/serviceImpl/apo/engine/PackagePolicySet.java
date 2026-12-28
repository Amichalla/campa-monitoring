package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;

/**
 * Package year policy of one policy version: inclusive age ranges per work category and package. The same ranges are
 * evaluated in SQL by the package generator; this class validates them and serves previews and tests.
 *
 * <pre>
 * PLANTATION  PACKAGE_1 [1,3]          PACKAGE_2 [5,5] [7,7] [10,10]
 * CIVIL_OTHER PACKAGE_1 [1,2]          PACKAGE_2 [6, open)   (more than 5 years; year 5 excluded)
 * </pre>
 */
public final class PackagePolicySet {

    public record AgeRange(WorkCategory category, PackageType packageType, int ageFrom, Integer ageTo) {
        public boolean contains(int age) {
            return age >= ageFrom && (ageTo == null || age <= ageTo);
        }

        boolean overlaps(AgeRange o) {
            long aEnd = ageTo == null ? Long.MAX_VALUE : ageTo;
            long bEnd = o.ageTo == null ? Long.MAX_VALUE : o.ageTo;
            return ageFrom <= bEnd && o.ageFrom <= aEnd;
        }
    }

    private final List<AgeRange> ranges;

    private PackagePolicySet(List<AgeRange> ranges) {
        this.ranges = ranges;
    }

    public static PackagePolicySet of(Collection<AgeRange> ranges) {
        List<String> errors = validate(ranges);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));
        return new PackagePolicySet(List.copyOf(ranges));
    }

    /**
     * Rules: category, package and start age required; start age at least 1 (YEAR 0 is the original year and never
     * eligible); end age not below start; ranges of one category must not overlap, so a record maps to at most one
     * package per reference year.
     */
    public static List<String> validate(Collection<AgeRange> ranges) {
        List<String> errors = new ArrayList<>();
        if (ranges == null || ranges.isEmpty()) {
            errors.add("At least one age range is required");
            return errors;
        }
        List<AgeRange> list = new ArrayList<>(ranges);
        for (AgeRange r : list) {
            if (r.category() == null || r.packageType() == null) errors.add("Category and package type are required");
            else if (r.ageFrom() < 1) errors.add(r.category() + " " + r.packageType() + ": age must start at 1 or later (year 0 is the original year)");
            else if (r.ageTo() != null && r.ageTo() < r.ageFrom()) errors.add(r.category() + " " + r.packageType() + ": end age " + r.ageTo() + " is before start age " + r.ageFrom());
        }
        if (!errors.isEmpty()) return errors;
        list.sort(Comparator.comparing(AgeRange::category).thenComparingInt(AgeRange::ageFrom));
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                AgeRange a = list.get(i), b = list.get(j);
                if (a.category() == b.category() && a.overlaps(b)) {
                    errors.add(a.category() + ": " + label(a) + " overlaps " + label(b));
                }
            }
        }
        return errors;
    }

    /** Package of a record of the category at the given activity age, if any. */
    public Optional<PackageType> evaluate(WorkCategory category, int age) {
        if (age < 1) return Optional.empty();
        for (AgeRange r : ranges) if (r.category() == category && r.contains(age)) return Optional.of(r.packageType());
        return Optional.empty();
    }

    public List<AgeRange> ranges() {
        return ranges;
    }

    /** Approved default policy (sections 11 and 12 of the requirement). */
    public static List<AgeRange> defaults() {
        return List.of(
                new AgeRange(WorkCategory.PLANTATION, PackageType.PACKAGE_1, 1, 3),
                new AgeRange(WorkCategory.PLANTATION, PackageType.PACKAGE_2, 5, 5),
                new AgeRange(WorkCategory.PLANTATION, PackageType.PACKAGE_2, 7, 7),
                new AgeRange(WorkCategory.PLANTATION, PackageType.PACKAGE_2, 10, 10),
                new AgeRange(WorkCategory.CIVIL_OTHER, PackageType.PACKAGE_1, 1, 2),
                new AgeRange(WorkCategory.CIVIL_OTHER, PackageType.PACKAGE_2, 6, null));
    }

    private static String label(AgeRange r) {
        return r.packageType() + " [" + r.ageFrom() + ", " + (r.ageTo() == null ? "open" : r.ageTo()) + "]";
    }
}
