package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.service.PayrollInputValidation.Deductions;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PayrollWorkbook {
    private static final List<String> HEADERS = List.of("employee_code", "bhxh_amount", "bhyt_amount",
            "bhtn_amount", "pit_amount");
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final String root;

    public PayrollWorkbook(@Value("${app.payroll.input.archive-root:}") String root) {
        this.root = root;
    }

    public record RowData(int row, String code, Deductions amounts) {}

    // Storage owns the immutable archive. The client cannot supply a path or replace the original.
    List<RowData> read(String key, long size, String digest) {
        if (root.isBlank()) throw new ConflictException("Chưa cấu hình kho tệp gốc Payroll.");
        if (size <= 0 || size > MAX_BYTES || !key.matches("payroll-input/[a-zA-Z0-9_-]{1,128}\\.xlsx"))
            throw new BusinessRuleException("Tệp nguồn Payroll không hợp lệ hoặc vượt 5 MiB.");
        byte[] bytes;
        Path directory = Path.of(root);
        if (!directory.isAbsolute()) throw new ConflictException("Kho tệp Payroll cần đường dẫn tuyệt đối.");
        var file = directory.resolve(key.substring("payroll-input/".length()));
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes((int) size + 1);
            if (bytes.length != size || !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(bytes)).equalsIgnoreCase(digest))
                throw new ConflictException("Tệp gốc không khớp với chứng từ.");
        } catch (IOException | NoSuchAlgorithmException | UnsupportedOperationException e) {
            throw new ConflictException("Không đọc được tệp gốc Payroll.");
        }
        return parse(bytes);
    }

    static List<RowData> parse(byte[] bytes) {
        try {
            // Bound expanded content before creating the in-memory workbook.
            try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                int entries = 0, total = 0;
                byte[] buffer = new byte[8192];
                while (zip.getNextEntry() != null) {
                    if (++entries > 256) throw invalid();
                    int n;
                    while ((n = zip.read(buffer)) != -1)
                        if ((total += n) > 16 * 1024 * 1024) throw invalid();
                }
            }
            try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                if (book.getNumberOfSheets() != 1 || book.isMacroEnabled() || !book.getExternalLinksTable().isEmpty())
                    throw invalid();
                var sheet = book.getSheetAt(0);
                var header = sheet.getRow(0);
                if (header == null || header.getLastCellNum() != 5 || sheet.getLastRowNum() > 1000) throw invalid();
                for (int i = 0; i < 5; i++)
                    if (!HEADERS.get(i).equals(text(header.getCell(i)))) throw invalid();
                var rows = new ArrayList<RowData>();
                for (var row : sheet) {
                    if (row.getRowNum() == 0) continue;
                    if (row.getLastCellNum() > 5) throw invalid();
                    String code = text(row.getCell(0)).strip().toUpperCase(Locale.ROOT);
                    Deductions amounts = null;
                    try {
                        amounts = new Deductions(amount(row.getCell(1)), amount(row.getCell(2)),
                                amount(row.getCell(3)), amount(row.getCell(4)));
                    } catch (BusinessRuleException | NumberFormatException ignored) {
                        // Retain the code for duplicate detection, even on an invalid row.
                    }
                    rows.add(new RowData(row.getRowNum() + 1, code, amounts));
                }
                if (rows.isEmpty()) throw invalid();
                return rows;
            }
        } catch (IOException | RuntimeException e) {
            throw invalid();
        }
    }

    private static String text(Cell cell) {
        return cell != null && cell.getCellType() == CellType.STRING ? cell.getStringCellValue() : "";
    }

    private static BigDecimal amount(Cell valueCell) {
        if (!(valueCell instanceof XSSFCell cell)) return null;
        if (cell.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell))
            return new BigDecimal(cell.getRawValue());
        String value = text(cell).strip();
        return value.matches("[0-9]+") ? new BigDecimal(value) : null;
    }

    private static BusinessRuleException invalid() {
        return new BusinessRuleException("Cần tệp XLSX một trang, đúng năm cột và từ 1 đến 1000 dòng dữ liệu.");
    }
}
