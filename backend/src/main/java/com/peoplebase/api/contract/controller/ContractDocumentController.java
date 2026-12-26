package com.peoplebase.api.contract.controller;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.web.ApiError;
import com.peoplebase.api.contract.dto.ContractDocument;
import com.peoplebase.api.contract.service.ContractDocumentService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/contracts/{id}/document")
public class ContractDocumentController {
    private final ContractDocumentService documents;

    @GetMapping
    public ResponseEntity<?> read(@PathVariable long id, @RequestParam Map<String,String> params, Authentication actor) {
        if (params.isEmpty()) return ResponseEntity.ok().headers(privateHeaders()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"hop-dong-"+id+".pdf\"")
                .body(documents.download(actor,id));
        if (!params.equals(Map.of("metadata","true"))) throw new BusinessRuleException("Tham số tài liệu không hợp lệ.");
        ContractDocument result=documents.metadata(actor,id);
        return ResponseEntity.ok().headers(privateHeaders()).body(result);
    }

    @PutMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> upload(@PathVariable long id, MultipartHttpServletRequest request, Authentication actor) {
        if (!Set.of("file").equals(request.getMultiFileMap().keySet()) || request.getFiles("file").size()!=1
                || request.getParameterMap().keySet().stream().anyMatch(k -> !k.equals("revision"))
                || request.getParameterValues("revision") != null && request.getParameterValues("revision").length != 1
                || request.getQueryString() != null) throw new BusinessRuleException("Chỉ gửi một tệp và phiên bản tài liệu hiện tại.");
        MultipartFile file=request.getFile("file");
        documents.upload(actor,id,file,request.getParameter("revision"));
        return ResponseEntity.noContent().headers(privateHeaders()).build();
    }

    private static HttpHeaders privateHeaders() {
        var headers=new HttpHeaders(); headers.setCacheControl("no-store"); headers.set("X-Content-Type-Options","nosniff");
        return headers;
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> unavailable(ResponseStatusException failure,HttpServletRequest request) {
        return ResponseEntity.status(failure.getStatusCode()).headers(privateHeaders()).body(new ApiError(LocalDateTime.now(),
                failure.getStatusCode().value(),"SERVICE_UNAVAILABLE","Dịch vụ tài liệu chưa sẵn sàng.",request.getRequestURI(),Map.of()));
    }
}
