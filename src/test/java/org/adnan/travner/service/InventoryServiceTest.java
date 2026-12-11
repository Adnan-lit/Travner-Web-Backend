package org.adnan.travner.service;

import org.adnan.travner.entry.ProductEntry;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class InventoryServiceTest {

    private MongoTemplate mongoTemplate;
    private InventoryService inventoryService;
    private final ObjectId scarfId = new ObjectId();
    private final ObjectId mugId = new ObjectId();

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        inventoryService = new InventoryService(mongoTemplate);
    }

    @Test
    void reservesStockWithConditionalDecrement() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "450", 5, true));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class)))
                .thenReturn(product(scarfId, "450", 3, true));

        inventoryService.reserve(List.of(line(scarfId, "450", 2)));

        verify(mongoTemplate).findAndModify(argThatQuery("stock_quantity", "$gte", 2),
                any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class));
    }

    @Test
    void rejectsWhenStockRunsOutAndNamesWhatIsLeft() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class))
                .thenReturn(product(scarfId, "450", 1, true));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class)))
                .thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.reserve(List.of(line(scarfId, "450", 2))));
        assertTrue(ex.getMessage().contains("Only 1"), ex.getMessage());
    }

    @Test
    void rejectsChangedPriceBeforeTouchingStock() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "500", 5, true));

        assertThrows(IllegalArgumentException.class,
                () -> inventoryService.reserve(List.of(line(scarfId, "450", 1))));
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(ProductEntry.class));
    }

    @Test
    void rejectsUnavailableProduct() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "450", 5, false));

        assertThrows(IllegalArgumentException.class,
                () -> inventoryService.reserve(List.of(line(scarfId, "450", 1))));
    }

    @Test
    void releasesEarlierLinesWhenALaterLineFails() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "450", 5, true));
        when(mongoTemplate.findById(mugId, ProductEntry.class)).thenReturn(product(mugId, "200", 0, true));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class)))
                .thenReturn(product(scarfId, "450", 4, true))
                .thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> inventoryService.reserve(List.of(
                line(scarfId, "450", 1), line(mugId, "200", 1))));

        verify(mongoTemplate).updateFirst(any(Query.class), any(Update.class), eq(ProductEntry.class));
    }

    @Test
    void untrackedStockIsNotDecremented() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "450", null, true));

        inventoryService.reserve(List.of(line(scarfId, "450", 3)));

        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(ProductEntry.class));
    }

    @Test
    void duplicateLinesAreMergedBeforeReserving() {
        when(mongoTemplate.findById(scarfId, ProductEntry.class)).thenReturn(product(scarfId, "450", 5, true));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class)))
                .thenReturn(product(scarfId, "450", 1, true));

        inventoryService.reserve(List.of(line(scarfId, "450", 2), line(scarfId, "450", 2)));

        verify(mongoTemplate, times(1)).findAndModify(argThatQuery("stock_quantity", "$gte", 4),
                any(Update.class), any(FindAndModifyOptions.class), eq(ProductEntry.class));
    }

    @Test
    void releaseIncrementsTrackedStock() {
        inventoryService.release(List.of(line(scarfId, "450", 2)));

        verify(mongoTemplate).updateFirst(any(Query.class), any(Update.class), eq(ProductEntry.class));
    }

    private static Query argThatQuery(String field, String operator, int value) {
        return org.mockito.ArgumentMatchers.argThat(query -> {
            Object condition = query.getQueryObject().get(field);
            return condition instanceof org.bson.Document doc && Integer.valueOf(value).equals(doc.get(operator));
        });
    }

    private static InventoryService.Line line(ObjectId id, String price, int qty) {
        return new InventoryService.Line(id.toHexString(), "Scarf", new BigDecimal(price), qty);
    }

    private static ProductEntry product(ObjectId id, String price, Integer stock, boolean available) {
        ProductEntry product = new ProductEntry();
        product.setId(id);
        product.setName("Scarf");
        product.setPrice(new BigDecimal(price));
        product.setStockQuantity(stock);
        product.setIsAvailable(available);
        return product;
    }
}
