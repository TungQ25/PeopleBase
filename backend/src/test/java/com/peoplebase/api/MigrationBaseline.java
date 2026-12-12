package com.peoplebase.api;

/** V32 belongs to Attendance PR #25. Exercise both classpaths until the branches converge. */
final class MigrationBaseline {
    private MigrationBaseline() {}

    static final int COUNT = MigrationBaseline.class.getResource(
            "/db/migration/V32__attendance_manual_processing.sql") == null ? 32 : 33;
}
