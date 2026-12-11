package org.adnan.travner.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.entry.ProductEntry;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stock reservation for checkout. Each decrement is a single conditional
 * findAndModify ({@code stock_quantity >= qty}), so two buyers can never both
 * take the last unit. Products with no stock figure ({@code null}) are not
 * tracked and are never decremented.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryService {

    private static final String STOCK = "stock_quantity";
    private static final String AVAILABLE = "is_available";

    private final MongoTemplate mongoTemplate;

    /** One cart line to reserve: the price the buyer saw and the quantity. */
    public record Line(String productId, String productName, BigDecimal unitPrice, int quantity) {
    }

    /**
     * Checks every line against the current product (exists, available, same
     * price) and then reserves stock. Either all lines are reserved or none:
     * on failure, lines already reserved are released before the exception
     * propagates (this also covers a MongoDB without transactions).
     *
     * @throws IllegalArgumentException with a buyer-facing message
     */
    public void reserve(List<Line> lines) {
        Map<String, Line> merged = merge(lines);
        Map<String, ProductEntry> products = new LinkedHashMap<>();
        for (Line line : merged.values()) {
            ProductEntry product = load(line.productId());
            if (product == null || !Boolean.TRUE.equals(product.getIsAvailable())) {
                throw new IllegalArgumentException(name(line) + " is no longer available. Remove it from your cart.");
            }
            if (product.getPrice() == null || line.unitPrice() == null
                    || product.getPrice().compareTo(line.unitPrice()) != 0) {
                throw new IllegalArgumentException("The price of " + name(line)
                        + " has changed. Remove it and add it to your cart again.");
            }
            products.put(line.productId(), product);
        }

        List<Line> reserved = new ArrayList<>();
        try {
            for (Line line : merged.values()) {
                ProductEntry product = products.get(line.productId());
                if (product.getStockQuantity() == null) {
                    continue; // untracked stock
                }
                Query query = new Query(Criteria.where("_id").is(new ObjectId(line.productId()))
                        .and(AVAILABLE).is(true)
                        .and(STOCK).gte(line.quantity()));
                ProductEntry updated = mongoTemplate.findAndModify(query,
                        new Update().inc(STOCK, -line.quantity()),
                        FindAndModifyOptions.options().returnNew(true), ProductEntry.class);
                if (updated == null) {
                    ProductEntry current = load(line.productId());
                    int left = current == null || current.getStockQuantity() == null ? 0
                            : Math.max(0, current.getStockQuantity());
                    throw new IllegalArgumentException(left == 0
                            ? name(line) + " is out of stock."
                            : "Only " + left + " of " + name(line) + " left. Lower the quantity in your cart.");
                }
                reserved.add(line);
            }
        } catch (RuntimeException e) {
            reserved.forEach(this::releaseQuietly);
            throw e;
        }
    }

    /** Returns stock for a cancelled order. Untracked products are left alone. */
    public void release(List<Line> lines) {
        merge(lines).values().forEach(this::releaseQuietly);
    }

    private void releaseQuietly(Line line) {
        try {
            if (!ObjectId.isValid(line.productId()) || line.quantity() <= 0) {
                return;
            }
            Query query = new Query(Criteria.where("_id").is(new ObjectId(line.productId()))
                    .and(STOCK).ne(null));
            mongoTemplate.updateFirst(query, new Update().inc(STOCK, line.quantity()), ProductEntry.class);
        } catch (RuntimeException e) {
            log.error("Could not return {} unit(s) of product {} to stock", line.quantity(), line.productId(), e);
        }
    }

    private ProductEntry load(String productId) {
        if (productId == null || !ObjectId.isValid(productId)) {
            return null;
        }
        return mongoTemplate.findById(new ObjectId(productId), ProductEntry.class);
    }

    private static Map<String, Line> merge(List<Line> lines) {
        Map<String, Line> merged = new LinkedHashMap<>();
        for (Line line : lines) {
            if (line.quantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be at least 1");
            }
            merged.merge(line.productId(), line, (a, b) ->
                    new Line(a.productId(), a.productName(), a.unitPrice(), a.quantity() + b.quantity()));
        }
        return merged;
    }

    private static String name(Line line) {
        return line.productName() == null || line.productName().isBlank() ? "A product" : "\"" + line.productName() + "\"";
    }
}
