package com.peoplebase.api.performance.service;

/** Typed availability for the new capture command; no source identity is exposed. */
public final class KPIEvidenceUnavailableException extends RuntimeException {
    private final String code;
    public KPIEvidenceUnavailableException(String code) {
        super(switch(code){
            case "KPI_UNBOUND" -> "Revision chưa cấu hình metric hệ thống.";
            case "KPI_UNSUPPORTED" -> "Phương pháp chấm chưa được hỗ trợ bởi nguồn hệ thống.";
            case "KPI_SOURCE_UNAVAILABLE" -> "Nguồn hệ thống chưa đủ chứng cứ hợp lệ để lấy thực đạt.";
            default -> throw new IllegalArgumentException("Unknown native evidence availability");
        });
        this.code=code;
    }
    public String code(){return code;}
}
