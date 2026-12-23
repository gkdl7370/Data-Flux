package com.flux.batch;

import com.flux.Data_Flux.DataFluxApplication;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.batch.core.*;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="FLUX_BENCH", matches="true")
@ActiveProfiles("test")
@SpringBootTest(classes=DataFluxApplication.class,
        properties={"spring.batch.job.enabled=false","spring.jpa.hibernate.ddl-auto=create-only",
                "spring.jpa.show-sql=false","spring.datasource.driver-class-name=org.postgresql.Driver",
                "spring.datasource.url=jdbc:postgresql://127.0.0.1:55483/${FLUX_DB:fluxbench}?reWriteBatchedInserts=true",
                "spring.datasource.username=fluxbench","spring.datasource.password=${PGPASSWORD}",
                "logging.level.root=ERROR"})
class ExcelPostgresBenchmarkTest {
    @Autowired JobLauncher launcher;
    @Autowired Job job;
    @Autowired JdbcTemplate jdbc;
    static final int ROWS = 100_000;

    private void generate(Path path) throws Exception {
        SXSSFWorkbook book = new SXSSFWorkbook(100);
        try (book; var out = Files.newOutputStream(path)) {
            var sheet = book.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("targetId");
            for (int i=0; i<ROWS; i++) {
                var row = sheet.createRow(i+1);
                row.createCell(0).setCellValue("OBS"+i);
                row.createCell(1).setCellValue(20260113);
                row.createCell(2).setCellValue("-");
                for (int h=0; h<24; h++) row.createCell(h+3).setCellValue(i*24+h);
            }
            book.write(out);
        } finally {
            book.dispose();
        }
    }

    @Test
    void ingest() throws Exception {
        Path path = Path.of("target/observations.xlsx");
        generate(path);
        assertEquals(0L,jdbc.queryForObject("select count(*) from standard_data_points", Long.class));
        System.gc();
        var heap = ManagementFactory.getMemoryMXBean();
        AtomicLong peak = new AtomicLong();
        var sampler = Executors.newSingleThreadScheduledExecutor();
        sampler.scheduleAtFixedRate(() -> peak.accumulateAndGet(heap.getHeapMemoryUsage().getUsed(),Math::max),
                0,10,TimeUnit.MILLISECONDS);
        long start=System.nanoTime();
        JobExecution run;
        try {
            run=launcher.run(job,new JobParametersBuilder().addString("run",UUID.randomUUID().toString())
                    .addString("header","true")
                    .addString("filePath",path.toAbsolutePath().toString()).toJobParameters());
        } finally {
            sampler.shutdownNow();
        }
        double seconds=(System.nanoTime()-start)/1e9;
        assertEquals(BatchStatus.COMPLETED,run.getStatus(),run.getAllFailureExceptions().toString());
        var step=run.getStepExecutions().iterator().next();
        assertEquals(ROWS,step.getReadCount());
        assertEquals(0,step.getSkipCount());
        // Each expected value determines both the station and the observation hour.
        Long correct=jdbc.queryForObject("""
            select count(distinct metric_value) from standard_data_points
            where metric_value between 0 and 2399999 and metric_value=trunc(metric_value)
            and origin_id='OBS'||(metric_value::int / 24)::text and metric_type='STANDARD'
            and occurred_at=timestamp '2026-01-13' + (metric_value::int % 24)*interval '1 hour'
            """,Long.class);
        assertEquals(ROWS*24L,correct);
        assertEquals(correct,jdbc.queryForObject("select count(*) from standard_data_points",Long.class));
        System.out.printf(java.util.Locale.ROOT,"VERIFIED rows=%d records=%d seconds=%.3f heapMiB=%.1f xlsxBytes=%d%n",
                ROWS,correct,seconds,peak.get()/1048576d,Files.size(path));
    }
}
