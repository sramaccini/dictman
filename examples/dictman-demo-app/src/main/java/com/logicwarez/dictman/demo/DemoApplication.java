package com.logicwarez.dictman.demo;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import com.logicwarez.dictman.DictionaryAdmin;
import com.logicwarez.dictman.EntryValues;
import com.logicwarez.dictman.ImportMode;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.NewEntry;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.web.DictmanAccessPolicy;

/**
 * Demo: regions and provinces (hierarchy across dictionaries), order statuses with Italian labels and their
 * translation to SAP codes. Start the infrastructure with {@code docker compose up -d}, then the application; the
 * REST API is under {@code /api/v1/dictionaries} and {@code /api/v1/mappings}.
 */
@SpringBootApplication
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }

    /** DEMO ONLY: everybody can read and write. A real application uses Spring Security or its own policy. */
    @Bean
    DictmanAccessPolicy dictmanAccessPolicy() {
        return new DictmanAccessPolicy() {
            @Override
            public boolean canRead(HttpServletRequest request) {
                return true;
            }

            @Override
            public boolean canWrite(HttpServletRequest request) {
                return true;
            }
        };
    }

    /** Seeds the demo dictionaries once; the imports are idempotent (MERGE). */
    @Bean
    ApplicationRunner seed(DictionaryAdmin admin) {
        return args -> {
            DictionaryAdmin global = admin.forTenant(null);
            if (global.dictionary("region").isEmpty()) {
                global.create(NewDictionary.of("region", "Regions"));
                global.create(new NewDictionary("province", "Provinces", null, "region"));
                global.create(NewDictionary.of("order.status", "Order status"));
                global.create(NewDictionary.of("sap.order.status", "SAP order status"));
            }
            global.importEntries("region", List.of(NewEntry.of("LOM", "Lombardia"), NewEntry.of("LAZ", "Lazio")),
                    ImportMode.MERGE);
            global.importEntries("province", List.of(
                    new NewEntry("MI", EntryValues.of("Milano").withParent("LOM")),
                    new NewEntry("BG", EntryValues.of("Bergamo").withParent("LOM")),
                    new NewEntry("RM", EntryValues.of("Roma").withParent("LAZ"))), ImportMode.MERGE);
            global.importEntries("order.status", List.of(
                    new NewEntry("NEW", EntryValues.of("New").withLabel("it", "Nuovo").withSortOrder(1)),
                    new NewEntry("SHIPPED", EntryValues.of("Shipped").withLabel("it", "Spedito").withSortOrder(2)),
                    new NewEntry("CLOSED", EntryValues.of("Closed").withLabel("it", "Chiuso").withSortOrder(3))),
                    ImportMode.MERGE);
            global.importEntries("sap.order.status", List.of(NewEntry.of("0010", "Open"),
                    NewEntry.of("0090", "Completed")), ImportMode.MERGE);
            if (global.mapping("order.status-sap").isEmpty()) {
                global.createMapping(NewMapping.of("order.status-sap", "order.status", "sap.order.status"));
            }
            global.importMappingEntries("order.status-sap",
                    java.util.Map.of("NEW", "0010", "SHIPPED", "0010", "CLOSED", "0090"), ImportMode.MERGE);
        };
    }
}
