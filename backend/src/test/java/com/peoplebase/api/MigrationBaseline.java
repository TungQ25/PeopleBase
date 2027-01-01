package com.peoplebase.api;

final class MigrationBaseline {
    private MigrationBaseline() {}

    static final java.util.List<String> VERSIONS = java.util.stream.IntStream.rangeClosed(1,76)
            .mapToObj(Integer::toString).toList();
    static final int COUNT = VERSIONS.size();
}
