package com.peoplebase.api.payroll.dto;

import com.peoplebase.api.payroll.enums.PayCalculationMethod;
import com.peoplebase.api.payroll.enums.PayComponentType;

public record PayComponentResponse(String code, PayComponentType direction,
                                   PayCalculationMethod calculationMethod, boolean rateBased) {}
