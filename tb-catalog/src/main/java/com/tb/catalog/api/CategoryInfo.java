package com.tb.catalog.api;

public record CategoryInfo(long id, Long parentId, String name, String status, int level) {}
