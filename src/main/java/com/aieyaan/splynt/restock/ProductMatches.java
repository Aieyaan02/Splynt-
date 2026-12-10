package com.aieyaan.splynt.restock;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ProductMatches {
    private final JdbcTemplate db;

    public ProductMatches(JdbcTemplate db) {
        this.db = db;
    }

    public record Pair(long first, long second) {
        static Pair of(long a, long b) {
            return new Pair(Math.min(a, b), Math.max(a, b));
        }
    }

    public record Decision(long first, long second, boolean same) {
        Pair pair() { return Pair.of(first, second); }
    }

    public List<Decision> decisions() {
        return db.query("""
            select first_product_id, second_product_id, same_product
            from fulfillment_product_matches order by first_product_id, second_product_id
            """, (rs, row) -> new Decision(rs.getLong(1), rs.getLong(2), rs.getBoolean(3)));
    }

    @Transactional
    public void save(long first, long second, boolean same) {
        if (first == second) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose two different products.");
        var pair = Pair.of(first, second);
        // Serialize reviews so two tabs cannot introduce conflicting match groups.
        db.queryForList("select singleton from platform_admin where singleton=1 for update", Integer.class);
        if (db.queryForList("select id from products where id in (?,?)", Long.class,
                pair.first(), pair.second()).size() != 2) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "A product is no longer in the catalog.");
        }
        var decisions = new ArrayList<>(decisions());
        decisions.removeIf(row -> row.pair().equals(pair));
        decisions.add(new Decision(pair.first(), pair.second(), same));
        var groups = new Groups(decisions);
        if (decisions.stream().anyMatch(row -> !row.same() && groups.same(row.first(), row.second()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This decision conflicts with a saved match. Review the related products first.");
        }
        int updated = db.update("""
            update fulfillment_product_matches set same_product=? where first_product_id=? and second_product_id=?
            """, same, pair.first(), pair.second());
        if (updated == 0) db.update("""
            insert into fulfillment_product_matches(first_product_id,second_product_id,same_product) values (?,?,?)
            """, pair.first(), pair.second(), same);
    }

    public static final class Groups {
        private final Map<Long, Long> roots = new HashMap<>();
        private final List<Pair> separate;

        Groups(List<Decision> decisions) {
            separate = decisions.stream().filter(row -> !row.same()).map(Decision::pair).toList();
            decisions.stream().filter(Decision::same).forEach(row -> union(row.first(), row.second()));
        }

        long root(long id) {
            while (roots.containsKey(id)) id = roots.get(id);
            return id;
        }

        private void union(long first, long second) {
            long a = root(first);
            long b = root(second);
            if (a != b) roots.put(Math.max(a, b), Math.min(a, b));
        }

        boolean same(long first, long second) {
            return root(first) == root(second);
        }

        void suggest(long first, long second) {
            long a = root(first);
            long b = root(second);
            if (a != b && separate.stream().noneMatch(pair -> {
                long x = root(pair.first());
                long y = root(pair.second());
                return (x == a && y == b) || (x == b && y == a);
            })) union(a, b);
        }
    }
}
