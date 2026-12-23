# Data-Flux: 대용량 데이터 안정성 보장 ETL 파이프라인

Java 17 · Spring Boot 3.2.1 · Spring Batch · Apache POI · PostgreSQL

## 📌 프로젝트 개요 (Overview)
**Data-Flux**는 개인 사무 자동화를 위한 토이 프로젝트에서 시작하여 현재는 실제 업무에서 발생한 대용량 데이터 적재 문제를 해결하는 과정에서 점진적으로 발전시킨 ETL 파이프라인 아키텍처입니다.

하루치 관측값을 시간대별 최대 24건으로 변환합니다. PostgreSQL 실험에서 **XLSX 10만 행 → 240만 건**을 적재하고 관측소·시각·유형·측정값을 전수 검증했습니다. [측정 조건과 재현 방법](docs/benchmark.md)

---

## 🏗️ 시스템 아키텍처 및 흐름도 (Architectural Flow)

1. **Reader**: XSSFReader와 StAX로 첫 시트의 XML을 순차적으로 읽습니다. 헤더는 명시적으로 지정합니다.
2. **Processor**: 빈 관측값은 제외하되 실제 0과 이후 시간대의 위치는 보존합니다.
3. **Writer**: 입력 100행을 한 트랜잭션으로 묶고 최대 2,400개의 관측값을 JdbcTemplate.batchUpdate로 저장합니다.

---

## 🧠 설계 의도 (Design Rationale): "Why This Architecture?"

### 1. Hybrid Persistence Strategy (JDBC + JPA)
* **문제**: JPA의 `IDENTITY` 전략은 Batch Insert를 지원하지 않아 대량 적재 시 성능 저하가 심각
* **해결**: 적재(Write)는 **JDBC Batch Insert**로 속도를 극복하고 조회 및 관리(Read/Management)는 **Spring Data JPA**를 활용하여 개발 생산성을 확보

### 2. 예비 인프라의 유지 (Service & Repository)
* **이유**: 현재는 배치 중심이나 본 시스템은 향후 **실시간 관리 대시보드 및 API 서버**로의 확장을 목표로 하고 있음
* **가치**: `DataPointService`와 `Repository`는 신규 API 개발 시 비즈니스 로직의 중복 없이 즉시 기능을 확장할 수 있도록 미리 형태만 작성

### 3. Chunk-oriented 아키텍처
Chunk는 변환 중인 객체 수를 제한하지만 Workbook 전체를 읽는 비용까지 줄이지는 못합니다. 그래서 읽기 방식도 스트리밍으로 변경했습니다.

## PostgreSQL 벤치마크

| 측정 항목 | WorkbookFactory + JDBC | StAX + JDBC |
|---|---:|---:|
| 파일 열기부터 Job 종료까지 | 44.168초 (1회) | **25.450초** (4회 중앙값) |
| JVM 사용 Heap 최대 표본 | 2,570.9 MiB | 87.8~101.9 MiB |
| 검증된 DB 레코드 | 2,400,000건 | 2,400,000건 |

두 방식 모두 JDBC 일괄 저장을 사용했습니다. 기존 1회 대비 소요 시간은 약 **42.4%** 줄었습니다. JPA 단건 저장과의 비교나 운영 실적은 아닙니다. [실행별 측정값과 한계](docs/benchmark.md)

## 기술 스택
* Java 17, Spring Boot 3.2.1, Spring Batch, Apache POI
* Spring Data JPA, JdbcTemplate, PostgreSQL 17.2
* JUnit 5, AssertJ, H2

## 🛠 핵심 기술 포인트 (Key Highlights)

#### 1. 1:24 시계열 데이터 분해 (Data Decomposition)
* 엑셀의 가로형 데이터(1일 1행)를 세로형 시계열 레코드로 변환하는 정밀 공정
* `Processor` 단계에서 시간대별 인덱스를 부여하여 데이터 활용도 극대화

#### 2. JDBC Bulk Insert를 통한 성능 최적화
* JPA `IDENTITY` 전략의 성능 한계를 극복하기 위해 `JdbcTemplate` 기반의 벌크 업데이트를 도입
* 입력 행 수와 실제 저장 건수를 분리해 검증합니다.

#### 3. 오류 처리 및 재시작
* 설정된 IllegalArgumentException은 최대 10건까지 건너뛰고 데드락에 대해 재시도합니다. 모든 오류를 무시하지 않습니다.
* 마지막 커밋의 읽기 위치를 저장합니다. 동일 파일에서 재시작 시 앞부분을 다시 탐색하며, 새 Job 실행의 중복 저장까지 막지는 않습니다.

## 로드맵 및 향후 발전 방향 (Roadmap & Evolution)

### 1. 데이터 분해 모델의 고도화 (Dynamic Sampling)
* **현재**: 고정된 1시간 단위(1:24) 데이터 분해 및 적재 수행
* **향후**: N초(10초, 30초 등) 단위로 무작위 유입되는 스트리밍 데이터를 실시간으로 정규화하는 아키텍처로로 확장 예정
* **기술적 목표**: 샘플링 주기에 관계없이 일관된 처리 성능($Throughput$)을 유지하며 데이터 밀도에 따른 유연한 스토리지 최적화 구현

### 2. DataPointService & Repository의 역할 확장
* **DataPointService (Intelligent Logic Layer)**:
    * 실시간으로 유입되는 불규칙한 데이터 포인트를 비즈니스 규칙에 따라 보정하거나 필터링하는 로직 추가
    * REST API와 결합하여 실시간 모니터링 및 대시보드에 즉각적인 데이터 피드 제공

* **DataPointRepository (Analytical Access Layer)**:
    * 대량의 시계열 데이터를 효율적으로 조회하기 위한 **인덱싱 최적화 및 파티셔닝 전략** 적용
    * 단순 CRUD를 넘어, 특정 기간의 트렌드 분석 및 통계 쿼리에 최적화된 **OLAP(Online Analytical Processing) 인터페이스**로 진화

### 3. 고성능 아키텍처의 지속적 강화
* JDBC Bulk Insert를 통해 검증된 적재 성능을 바탕으로 데이터 유입량이 폭증하더라도 선형적인 성능 확장이 가능한 **수평적 확장(Scale-out)** 구조 지향

---

## 시작하기

```bash
git clone https://github.com/gkdl7370/Data-Flux.git
cd Data-Flux
./mvnw clean verify
```

기본 검증은 H2 적재, 시계열 분해, 결측값·0 구분, 체크포인트 복원을 확인합니다. [GitHub Actions](.github/workflows/ci.yml)에서도 실행됩니다. 대용량 테스트는 별도 PostgreSQL을 준비하고 명시적으로 활성화해야 합니다.

- [입력 규격, 실행 방법 및 벤치마크 기록](docs/benchmark.md)
- [10만 행 생성 및 전수 검증 코드](src/test/java/com/flux/batch/ExcelPostgresBenchmarkTest.java)
