package za.co.speedoh.repository;

import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.User;

import java.util.Locale;
import java.util.Objects;

public final class OrderSpecifications {

    private OrderSpecifications() {
    }

    public static Specification<Order> notDeleted() {
        return (root, query, cb) -> cb.isNull(root.get("deletedAt"));
    }

    public static Specification<Order> matchesSearch(String search) {
        return (root, query, cb) -> {
            if (Objects.isNull(search)) {
                return cb.conjunction();
            }
            var pattern = toContainsPattern(search);
            Join<Order, User> customer = root.join("user", JoinType.INNER);
            return cb.or(
                    cb.like(cb.lower(root.<String>get("code")), pattern, '\\'),
                    cb.like(cb.lower(customer.<String>get("name")), pattern, '\\'),
                    cb.like(cb.lower(customer.<String>get("email")), pattern, '\\')
            );
        };
    }

    public static Specification<Order> withDetails() {
        return (root, query, cb) -> {
            if (isCountQuery(query)) {
                return cb.conjunction();
            }
            root.fetch("user", JoinType.INNER);
            root.fetch("driver", JoinType.LEFT);
            root.fetch("paymentMethod", JoinType.LEFT);
            return cb.conjunction();
        };
    }

    private static boolean isCountQuery(CriteriaQuery<?> query) {
        return Long.class.equals(query.getResultType()) || long.class.equals(query.getResultType());
    }

    private static String toContainsPattern(String search) {
        var escaped = search.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
