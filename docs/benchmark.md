# Data-Flux | XLSX 10만 행 실측

Windows, JDK 21, PostgreSQL 17.2(로컬), Maven Surefire -Xmx4g. 기준 소스는 `574bb5b` 작업본이다. 두 방식 모두 Spring Batch 입력 100행 단위, JdbcTemplate.batchUpdate(최대 2,400건), reWriteBatchedInserts=true, 빈 DB, Hibernate 생성 테이블과 IDENTITY PK를 사용했다. JPA 단건 저장과 비교한 결과가 아니다.

| 방식 | 소요 시간(초) | 관측 최대 JVM Heap(MiB) |
|---|---:|---:|
| 기존 WorkbookFactory + JDBC | 44.168 | 2570.9 |
| StAX + JDBC 1 | 25.374 | 87.8 |
| StAX + JDBC 2 | 27.458 | 88.1 |
| StAX + JDBC 3 | 25.526 | 101.9 |
| StAX + JDBC 4 | 24.841 | 99.3 |

개선 과정에서 같은 입력 규칙으로 성공한 4회 중앙값은 25.450초(약 94,303건/초), 기존 1회 대비 약 42.4% 단축. 첫 실행 후 날짜 파싱과 앱 스캔 설정을 정리했다. 3회차에는 별도 H2 테스트 기대값 오류가 있었으며 4회차에 전체 테스트 통과. 기준선이 1회이고 일부 실행은 다른 테스트와 JVM을 공유하므로 일반화된 성능 보장이나 운영 실적이 아니다.

- 매번 SXSSF로 같은 값의 헤더 1행 + 100,000행(관측소 ID, YYYYMMDD, 구분값, 24개 정수)을 생성한다. 약 9.6MB, 결측 없음. Excel 생성, Spring 기동, 결과 검증은 측정에서 제외한다.
- 파일 열기부터 동기식 Job 종료까지 측정한다. 기존 방식은 setFilePath 호출부터, 변경 후에는 Job 내 Reader.open부터 파일을 연다. 힙은 10ms 주기 MemoryMXBean 표본의 최대값이며 RSS나 상한이 아니다.
- 입력 10만 행, skip 0건, DB 총 240만 건과 0~2399999의 고유 정수 측정값 각각에 맞는 관측소, 유형, 시각을 SQL로 전수 검증한다. 단순 Job 완료 여부만 확인하지 않는다.
- 운영 DB의 인덱스, 네트워크 지연, 문자열 분포와 다를 수 있다. POI 공유 문자열 테이블은 별도 메모리를 사용한다. 이전의 12초 또는 100MB 미만 고정 사용 주장는 이 테스트로 검증되지 않았다.

## 재실행

일반 테스트는 ./mvnw test (H2). 대용량 테스트는 명시적으로만 실행된다. 로컬 127.0.0.1:55483에 테스트 전용 PostgreSQL과 fluxbench 사용자, 해당 사용자가 소유한 **새 빈 DB**를 준비한다. 운영 DB 사용 금지. 접속 비밀번호는 PGPASSWORD 환경변수로 전달한다. 테이블과 데이터를 생성하므로 매번 새 DB를 지정한다.

```powershell
$env:FLUX_BENCH='true'
$env:FLUX_DB='fluxbench'
.\mvnw.cmd '-DargLine=-Xmx4g' '-Dtest=ExcelPostgresBenchmarkTest' test
```

현재 테스트는 개선 버전을 실행한다. 기존 수치는 교체 전 Reader에서 측정한 기록이다.

## 입력 계약

앱 시작 시 자동 실행은 기본 비활성이다. DB 스키마를 준비하고 실행 시 --spring.batch.job.enabled=true filePath=경로.xlsx header=true 로 지정한다. 헤더가 없으면 header=false(기본값). 첫 시트 A열 관측소 ID(선행 0은 문자열로 입력), B열 YYYYMMDD 정수 또는 문자열, D~AA열 0~23시 숫자. Excel 날짜 일련번호나 수식 계산은 지원하지 않는다. 빈 측정칸은 제외하고 실제 0은 보존한다. 같은 Job 인스턴스 재시작은 동일 파일에서 체크포인트까지 순차 재탐색한다. 새 Job 인스턴스의 중복 삽입은 방지하지 않는다.
