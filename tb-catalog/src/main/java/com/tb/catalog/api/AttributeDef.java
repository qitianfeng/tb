package com.tb.catalog.api;

import java.util.List;

public record AttributeDef(long id, String name, String type, boolean required, boolean spec, int sort, List<OptionDef> options) {
    public boolean hasOption(String value) {
        return options != null && options.stream().anyMatch(o -> o.value().equals(value));
    }
}
