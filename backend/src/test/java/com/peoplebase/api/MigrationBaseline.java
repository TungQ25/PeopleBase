package com.peoplebase.api;

final class MigrationBaseline {
    private MigrationBaseline() {}

    // V65 belongs to the isolated, uncommitted Expiration candidate.
    static final java.util.List<String> VERSIONS = java.util.stream.Stream.concat(
            java.util.stream.IntStream.rangeClosed(1,64).mapToObj(Integer::toString),
            java.util.stream.Stream.of("66")).toList();
    static final int COUNT = VERSIONS.size();
}
