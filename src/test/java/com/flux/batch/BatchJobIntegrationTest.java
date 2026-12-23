package com.flux.batch;

import com.flux.Data_Flux.DataFluxApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.File;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBatchTest
@SpringBootTest(classes = DataFluxApplication.class)
@ActiveProfiles("test")
public class BatchJobIntegrationTest {

    @Autowired
    private JobLauncherTestUtils jobLauncherTestUtils;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    @DisplayName("엑셀 파일을 읽어 DB에 적재")
    public void batchJobTest() throws Exception {
        // given
        // 파일 경로 설정
        String filePath = new File("src/test/resources/sample.xlsx").getAbsolutePath();

        // when
        JobParameters jobParameters = new JobParametersBuilder()
                .addString("filePath", filePath)
                .addLong("time", System.currentTimeMillis())
                .toJobParameters();

        JobExecution jobExecution = jobLauncherTestUtils.launchJob(jobParameters);

        // then
        assertThat(jobExecution.getExitStatus().getExitCode()).isEqualTo("COMPLETED");

        // DB 저장 확인
        // sample.xlsx has three data rows, no header.
        assertThat(jdbc.queryForObject("select count(*) from standard_data_points", Long.class)).isEqualTo(72);
        assertThat(jdbc.queryForObject(
                "select count(*) from standard_data_points where origin_id='SEOUL_01'", Long.class)).isEqualTo(24);
    }
}
