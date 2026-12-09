package com.peoplebase.api.lifecycle.enums;

/** V5 actions change organizational units or management level, never Position. */
public enum PersonnelChangeActionType {
    TEAM_TRANSFER,
    DEPARTMENT_TRANSFER,
    PROMOTION,
    DEMOTION,
    MANAGER_ASSIGNMENT
}
