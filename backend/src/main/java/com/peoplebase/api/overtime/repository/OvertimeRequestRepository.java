package com.peoplebase.api.overtime.repository;

import com.peoplebase.api.overtime.entity.*;
import com.peoplebase.api.overtime.enums.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OvertimeRequestRepository extends JpaRepository<OvertimeRequest, Long> {
    @Query("select r from OvertimeRequest r where r.workflowRequest.requester.id=:account order by r.workflowRequest.createdAt desc,r.id desc")
    List<OvertimeRequest> findByRequester(@Param("account") Long requesterAccountId);

    @Query("select r from OvertimeRequest r where r.employeeId=:employee order by r.workflowRequest.createdAt desc,r.id desc")
    List<OvertimeRequest> findByTargetEmployee(@Param("employee") Long employeeId);

    @Query("select d from OvertimeRequestDetail d where d.requestId=:request order by d.detailNo")
    List<OvertimeRequestDetail> findDetails(@Param("request") Long requestId);

    @Query("select d from OvertimeRequestDetail d where d.requestId=:request and d.detailNo=:number")
    Optional<OvertimeRequestDetail> findDetail(@Param("request") Long requestId, @Param("number") Integer detailNo);
}
