package com.flux.batch.processor;

import com.flux.Data_Flux.entity.DataPoint;
import com.flux.dto.DataPacket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DataDecompositionProcessorTest {

    private final DataDecompositionProcessor processor = new DataDecompositionProcessor();

    @Test
    @DisplayName("시간별 payload 값을 DataPoint 목록으로 분해한다")
    void processExpandsHourlyPayloadIntoDataPoints() throws Exception {
        DataPacket packet = DataPacket.builder()
                .targetId("OBS-001")
                .referenceDate("20260220")
                .type("FLOW")
                .payload(List.of(1.0, 2.5, 3.0))
                .build();

        List<DataPoint> result = processor.process(packet);

        assertThat(result).hasSize(3);
        assertThat(result)
                .extracting(DataPoint::getOccurredAt)
                .containsExactly(
                        LocalDateTime.of(2026, 2, 20, 0, 0),
                        LocalDateTime.of(2026, 2, 20, 1, 0),
                        LocalDateTime.of(2026, 2, 20, 2, 0)
                );
        assertThat(result)
                .allSatisfy(point -> {
                    assertThat(point.getOriginId()).isEqualTo("OBS-001");
                    assertThat(point.getMetricType()).isEqualTo("FLOW");
                });
    }

    @Test
    @DisplayName("payload 중 null 값은 건너뛰되 시간 인덱스는 유지한다")
    void processSkipsNullPayloadValuesWithoutShiftingHourIndex() throws Exception {
        DataPacket packet = DataPacket.builder()
                .targetId("OBS-002")
                .referenceDate("20260220")
                .type("RAIN")
                .payload(Arrays.asList(10.0, null, 30.0))
                .build();

        List<DataPoint> result = processor.process(packet);

        assertThat(result).hasSize(2);
        assertThat(result)
                .extracting(DataPoint::getOccurredAt)
                .containsExactly(
                        LocalDateTime.of(2026, 2, 20, 0, 0),
                        LocalDateTime.of(2026, 2, 20, 2, 0)
                );
        assertThat(result)
                .extracting(DataPoint::getMetricValue)
                .containsExactly(10.0, 30.0);
    }
}
