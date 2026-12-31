package com.catalog_service.demo.catalog.rules;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.rules.PackageStructure.BundleNode;
import com.catalog_service.demo.catalog.rules.PackageStructure.PriceVersion;
import com.catalog_service.demo.catalog.rules.PackageStructure.ProductNode;

/**
 * The structural publish rules of docs/catalog-redesign.md, section 6, that {@code activate}
 * (step 5) is to enforce: S1, S2 and S4-S10. S3 is enforced by the database at all times, so stored
 * rows cannot break it and it is not checked here. Bundle and product types are labels: apart from
 * S6 (PAYMENT products are priced), no rule depends on them. Every broken rule is returned, grouped by rule in ID order,
 * so an admin can fix everything in one pass. A package definition reports the same list as
 * warnings while the package is still a draft (section 15).
 */
public final class PublishRules {

    /** S9: bundles may nest at most this many levels below the package; a top-level bundle is level 1. */
    public static final int MAX_DEPTH = 5;

    private PublishRules() {
    }

    /** The rules {@code pkg} breaks if it were activated at {@code at}. */
    public static List<RuleViolation> check(PackageStructure pkg, Instant at) {
        return new Evaluation(pkg).run(at);
    }

    private static final class Evaluation {

        private final PackageStructure pkg;
        private final Map<String, BundleNode> bundles = new LinkedHashMap<>();
        private final Map<String, List<BundleNode>> children = new HashMap<>();
        private final Map<String, List<ProductNode>> productsOf = new HashMap<>();
        /** Bundles whose parent chain reaches a top-level bundle, with their level (top level = 1). */
        private final Map<String, Integer> levels = new LinkedHashMap<>();
        private final Map<String, Boolean> satisfiable = new HashMap<>();

        Evaluation(PackageStructure pkg) {
            this.pkg = pkg;
            for (BundleNode bundle : pkg.bundles()) {
                bundles.putIfAbsent(bundle.bundleId(), bundle);
                if (bundle.parentBundleId() != null) {
                    children.computeIfAbsent(bundle.parentBundleId(), id -> new ArrayList<>()).add(bundle);
                }
            }
            for (ProductNode product : pkg.products()) {
                productsOf.computeIfAbsent(product.bundleId(), id -> new ArrayList<>()).add(product);
            }
        }

        List<RuleViolation> run(Instant at) {
            List<RuleViolation> violations = new ArrayList<>();
            List<RuleViolation> s8 = new ArrayList<>();
            List<RuleViolation> s9 = new ArrayList<>();
            placeInTree(s8, s9);

            s1(violations);
            s2(violations);
            s4(violations);
            s5(violations);
            s6(violations, at);
            s7(violations);
            violations.addAll(s8);
            violations.addAll(s9);
            s10(violations);
            return violations;
        }

        /** S8 (every parent chain reaches the top level) and S9 (depth), from each bundle's parent chain. */
        private void placeInTree(List<RuleViolation> s8, List<RuleViolation> s9) {
            for (BundleNode bundle : bundles.values()) {
                Set<String> seen = new HashSet<>();
                BundleNode current = bundle;
                int level = 0;
                boolean reachesTop = false;
                while (current != null && seen.add(current.bundleId())) {
                    level++;
                    if (current.parentBundleId() == null) {
                        reachesTop = true;
                        break;
                    }
                    current = bundles.get(current.parentBundleId());
                }
                if (!reachesTop) {
                    s8.add(new RuleViolation("S8", bundle.bundleId(), null, "following parent_bundle_id from "
                            + bundle.bundleId() + " never reaches a top-level bundle (a cycle)"));
                    continue;
                }
                levels.put(bundle.bundleId(), level);
                if (level > MAX_DEPTH) {
                    s9.add(new RuleViolation("S9", bundle.bundleId(), null, bundle.bundleId() + " is nested "
                            + level + " levels below the package; at most " + MAX_DEPTH + " are allowed"));
                }
            }
        }

        private void s1(List<RuleViolation> violations) {
            if (topLevel().isEmpty()) {
                violations.add(new RuleViolation("S1", null, null, "the package has no top-level bundle"));
            }
        }

        /**
         * S2: every bundle holds an item, and at least {@code min_select} pickable ones: active
         * products, or child bundles that can be satisfied (that hold at least their own
         * {@code min_select} pickable items). Bundles in a cycle are reported by S8 only.
         */
        private void s2(List<RuleViolation> violations) {
            for (BundleNode bundle : bundles.values()) {
                if (!levels.containsKey(bundle.bundleId())) {
                    continue;
                }
                int items = productsOf(bundle).size() + childrenOf(bundle).size();
                if (items == 0) {
                    violations.add(new RuleViolation("S2", bundle.bundleId(), null,
                            bundle.bundleId() + " holds no product and no child bundle"));
                } else if (pickableItems(bundle) < bundle.minSelect()) {
                    violations.add(new RuleViolation("S2", bundle.bundleId(), null, bundle.bundleId() + " has "
                            + pickableItems(bundle) + " pickable items but min_select " + bundle.minSelect()));
                }
            }
        }

        private int pickableItems(BundleNode bundle) {
            int pickable = (int) productsOf(bundle).stream().filter(ProductNode::active).count();
            for (BundleNode child : childrenOf(bundle)) {
                if (canBeSatisfied(child)) {
                    pickable++;
                }
            }
            return pickable;
        }

        /** Only called for bundles that reach the top level, so the recursion ends at the leaves. */
        private boolean canBeSatisfied(BundleNode bundle) {
            Boolean known = satisfiable.get(bundle.bundleId());
            if (known == null) {
                known = pickableItems(bundle) >= bundle.minSelect();
                satisfiable.put(bundle.bundleId(), known);
            }
            return known;
        }

        /**
         * S4: a required bundle is always in the order (when its parent is), with nothing chosen by
         * the customer, so its pre-selected direct items (DEFAULT and MANDATORY products and
         * required child bundles) must already satisfy {@code min_select} and {@code max_select}.
         * Bundles in a cycle are reported by S8 only.
         */
        private void s4(List<RuleViolation> violations) {
            for (BundleNode bundle : bundles.values()) {
                if (!bundle.required() || !levels.containsKey(bundle.bundleId())) {
                    continue;
                }
                long preselected = productsOf(bundle).stream().filter(product -> product.selection().preselected())
                        .count() + childrenOf(bundle).stream().filter(BundleNode::required).count();
                boolean tooFew = preselected < bundle.minSelect();
                boolean tooMany = bundle.maxSelect() != null && preselected > bundle.maxSelect();
                if (tooFew || tooMany) {
                    violations.add(new RuleViolation("S4", bundle.bundleId(), null, "required bundle "
                            + bundle.bundleId() + " pre-selects " + preselected + " items (DEFAULT and MANDATORY"
                            + " products and required child bundles) but needs min_select " + bundle.minSelect()
                            + (bundle.maxSelect() == null ? "" : " and max_select " + bundle.maxSelect())
                            + ", so its pre-filled order would be invalid"));
                }
            }
        }

        /**
         * S5: an optional bundle is offered with nothing pre-selected, so it has no DEFAULT
         * product. MANDATORY products are allowed: they join the order when the customer takes the
         * bundle.
         */
        private void s5(List<RuleViolation> violations) {
            for (BundleNode bundle : bundles.values()) {
                if (bundle.required()) {
                    continue;
                }
                for (ProductNode product : productsOf(bundle)) {
                    if (product.selection() == ProductSelection.DEFAULT) {
                        violations.add(new RuleViolation("S5", bundle.bundleId(), product.productId(), "optional"
                                + " bundle " + bundle.bundleId() + " pre-selects DEFAULT product "
                                + product.productId() + "; an optional bundle is offered with nothing pre-selected"));
                    }
                }
            }
        }

        /** S6: every PAYMENT product has a price version valid at {@code at}. */
        private void s6(List<RuleViolation> violations, Instant at) {
            for (ProductNode product : pkg.products()) {
                if (product.type() == CatalogProductType.PAYMENT
                        && pricesOf(product.productId()).stream().noneMatch(price -> price.covers(at))) {
                    violations.add(new RuleViolation("S6", product.bundleId(), product.productId(),
                            "PAYMENT product " + product.productId() + " has no price valid at " + at));
                }
            }
        }

        /** S7: every price version of the package's products is in one currency. */
        private void s7(List<RuleViolation> violations) {
            Set<String> currencies = new TreeSet<>();
            Set<String> productIds = new LinkedHashSet<>();
            pkg.products().forEach(product -> productIds.add(product.productId()));
            for (String productId : productIds) {
                pricesOf(productId).forEach(price -> currencies.add(price.currency()));
            }
            if (currencies.size() > 1) {
                violations.add(new RuleViolation("S7", null, null,
                        "the package's prices use more than one currency: " + String.join(", ", currencies)));
            }
        }

        /** S10: within one bundle, its products and child bundles use each display order once. */
        private void s10(List<RuleViolation> violations) {
            for (BundleNode bundle : bundles.values()) {
                Set<Integer> orders = new HashSet<>();
                Set<Integer> repeated = new TreeSet<>();
                productsOf(bundle).forEach(product -> {
                    if (!orders.add(product.displayOrder())) {
                        repeated.add(product.displayOrder());
                    }
                });
                childrenOf(bundle).forEach(child -> {
                    if (!orders.add(child.displayOrder())) {
                        repeated.add(child.displayOrder());
                    }
                });
                if (!repeated.isEmpty()) {
                    violations.add(new RuleViolation("S10", bundle.bundleId(), null, "in " + bundle.bundleId()
                            + ", display order " + repeated + " is used by more than one product or child bundle"));
                }
            }
        }

        private List<BundleNode> topLevel() {
            return bundles.values().stream().filter(bundle -> bundle.parentBundleId() == null).toList();
        }

        private List<ProductNode> productsOf(BundleNode bundle) {
            return productsOf.getOrDefault(bundle.bundleId(), List.of());
        }

        private List<BundleNode> childrenOf(BundleNode bundle) {
            return children.getOrDefault(bundle.bundleId(), List.of());
        }

        private List<PriceVersion> pricesOf(String productId) {
            return pkg.prices().getOrDefault(productId, List.of());
        }
    }
}
