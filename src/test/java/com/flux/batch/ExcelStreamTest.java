package com.flux.batch;

import com.flux.batch.reader.ExcelItemReader;
import com.flux.batch.processor.DataDecompositionProcessor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.item.ExecutionContext;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.assertThat;

class ExcelStreamTest {
    @Test
    void preservesZerosAndSparseHoursAcrossRestart(@TempDir Path dir) throws Exception {
        var file = dir.resolve("sparse.xlsx");
        try (var book = new XSSFWorkbook(); var out = Files.newOutputStream(file)) {
            var sheet = book.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("targetId");
            for (int n=1; n<=2; n++) {
                var row = sheet.createRow(n);
                row.createCell(0).setCellValue("00"+n);
                row.createCell(1).setCellValue(20260113);
                row.createCell(3).setCellValue(0);
                row.createCell(26).setCellValue(1.25);
            }
            book.write(out);
        }
        var context = new ExecutionContext();
        var reader = new ExcelItemReader(file.toString(), true);
        reader.open(context);
        try {
            var first = reader.read();
            assertThat(first.getTargetId()).isEqualTo("001");
            var points = new DataDecompositionProcessor().process(first);
            assertThat(points).hasSize(2);
            assertThat(points.get(0).getMetricValue()).isZero();
            assertThat(points.get(1).getOccurredAt().getHour()).isEqualTo(23);
            reader.update(context);
        } finally {
            reader.close();
        }
        var resumed = new ExcelItemReader(file.toString(), true);
        resumed.open(context);
        try {
            assertThat(resumed.read().getTargetId()).isEqualTo("002");
            assertThat(resumed.read()).isNull();
        } finally {
            resumed.close();
        }
    }
}
