package com.peoplebase.api;

/** V1–31 plus V34. V32 and V33 are owned by the pending Attendance and Leave branches. */
final class OvertimeMigrationBaseline {
    private OvertimeMigrationBaseline() {}

    static final int COUNT = 32 + present("V32__attendance_manual_processing.sql")
            + present("V33__leave_management.sql");

    private static int present(String file) {
        return OvertimeMigrationBaseline.class.getResource("/db/migration/"+file)==null ? 0 : 1;
    }
}
