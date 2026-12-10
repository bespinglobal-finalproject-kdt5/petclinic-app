# 화면은 열리는데 보호자 조회가 안 되는 상황을 확인하는 API

## 왜 필요한가요?

병원 접수 직원이 PetClinic을 열었는데 메뉴와 로고는 정상입니다. 그런데 보호자를 검색하면 오류가 납니다. 화면 파일은 S3와 CloudFront가 제공하고 보호자 데이터는 EKS의 WAS가 DB에서 읽기 때문에, 화면이 열린다는 사실만으로 DB까지 정상이라고 판단할 수 없습니다.

기존 외부 검사는 `/petclinic/`의 HTML에 `SpringPetclinicAngular`가 있는지만 봅니다. 이번 API는 `/petclinic/api/health/database`에 요청할 때 WAS가 실제 보호자 테이블을 읽어 봅니다. 정상이라면 `200 PETCLINIC_DB_OK`, 실패하면 `503 PETCLINIC_DB_UNAVAILABLE`을 반환합니다. 오류 메시지, DB 주소, 비밀번호, 보호자 정보는 응답에 넣지 않습니다.

## 기존 코드와 무엇이 달라지나요?

변경 전에는 외부 감시에서 사용할 전용 DB 조회 API가 없었습니다. 이제 `DatabaseHealthController`가 아래 작업을 수행합니다.

```java
// WAS의 기존 DataSource를 사용하므로 진료 API와 같은 DB 접속 정보·연결 풀을 쓴다.
this.jdbc = new JdbcTemplate(dataSource);
this.jdbc.setQueryTimeout(1);

// 보호자 테이블의 조회 가능 여부를 확인한다. 최대 한 행이며 실제 보호자 값은 읽지 않는다.
this.jdbc.query("SELECT 1 FROM owners LIMIT 1", result -> { return null; });
```

- `SELECT 1`만 실행하면 DB에 연결되는지는 확인해도 `owners` 테이블의 누락이나 조회 권한 오류는 확인하지 못합니다. 그래서 실제 테이블을 대상으로 합니다.
- 보호자가 아직 한 명도 등록되지 않았어도 쿼리가 정상 실행되면 성공입니다. 데이터를 넣거나 수정하거나 삭제하지 않습니다.
- 1초 제한은 SQL 실행 제한입니다. 연결 풀 대기 시간은 기존 Hikari의 `connectionTimeout`을 따릅니다. 전체 HTTP 요청이 무조건 1초 안에 끝난다는 뜻은 아닙니다. 외부 검사는 시간 초과도 실패로 판단합니다.
- 성공·실패 응답 모두 `Cache-Control: no-store`입니다. CloudFront의 기존 `/petclinic/api/*` 경로도 `CachingDisabled`를 사용하므로 예전 성공 응답을 정상으로 오인하지 않게 합니다.
- 인증을 켠 환경에서도 이 GET 경로 하나만 익명 접근을 허용합니다. 기존 진료 API의 인증은 그대로 유지합니다. 검사에 사용할 계정·비밀번호를 Route 53에 저장하지 않습니다.

## Kubernetes는 어떻게 연결되나요?

확인한 Kubernetes main은 `16755b8073f1932bfd7ddcdd3b143c6b959017d3`입니다.

1. 사용자와 같은 도메인의 `/petclinic/api/health/database`로 접속합니다.
2. CloudFront의 `/petclinic/api/*` 동작이 내부 ALB로 전달합니다.
3. `networking/internal/gateway.yaml`의 `HTTPRoute`는 `/petclinic/api` 하위 요청을 `was-blue:9966`으로 전달합니다. 확인한 main은 Blue 가중치 100입니다.
4. `apps/was/service-blue.yaml`이 `app: was-blue`인 Pod의 9966 포트로 전달합니다.
5. WAS는 `was-db-config`와 `was-rds-db`에서 주입받은 기존 DB 설정으로 조회합니다. DB 주소나 비밀번호를 이번 코드에 새로 적지 않습니다.

**기존 API 하위 경로이므로 Kubernetes 경로를 새로 추가할 필요는 없습니다.** 다만 Deployment는 이미지 digest가 고정되어 있습니다. 이 PR을 병합해 새 이미지를 만들어도 기존 Pod가 저절로 새 코드를 실행하는 것은 아닙니다. WAS/CD 담당자가 팀 배포 절차로 새 이미지 digest를 활성 Deployment에 반영해야 합니다. 나중에 Green으로 전환할 계획이면 Green도 이 API를 포함한 이미지여야 합니다.

현재 readiness와 ALB 대상 검사에는 `readinessState,db`가 포함되어 있고 liveness는 `livenessState`입니다. DB가 끊겨 Pod가 준비되지 않았다고 판단되면 외부 요청은 WAS의 503 대신 ALB의 503/504를 받을 수도 있습니다. 외부 검사에서는 둘 다 비정상입니다. 이번 API를 liveness로 사용하도록 바꾸지는 않습니다.

## 병원에서는 어떤 알림으로 이어지나요?

| 상황 | 화면 검사 | API 검사와 의미 |
|---|---|---|
| 평소 진료 중 | 정상 | DB 조회 성공, 정상 |
| DB 접속 정보 오류 또는 DB 연결 불가 | 화면은 정상일 수 있음 | 503 또는 시간 초과, 보호자 조회 경로 확인 필요 |
| 보호자 테이블 누락 또는 조회 권한 회수 | 화면은 정상일 수 있음 | 503, 실제 테이블 조회 불가 |
| ALB나 WAS가 응답하지 않음 | 화면은 정상일 수 있음 | 실패, DB 자체 고장이라고 단정할 수는 없음 |
| 재구축 직후 보호자 0명 | 정상 | 조회 가능하면 정상 |
| 특정 진료 기능의 코드 오류 | 정상일 수 있음 | 이 작은 조회는 정상일 수 있음. 업무 API 전체를 검증하는 검사는 아님 |

## 어떤 순서로 적용하나요?

1. APP 담당자가 이 PR을 검토합니다. CI의 임시 PostgreSQL에서 검사하고 새 WAS 이미지를 만듭니다.
2. WAS/CD 담당자가 Kubernetes의 활성 배포에 새 이미지를 반영합니다. 현재 요청을 받지 않는 오래된 이미지만 바꿔서는 안 됩니다.
3. 인프라 담당자가 아래 외부 응답을 확인합니다. 상태가 200이고 본문이 정확히 `PETCLINIC_DB_OK`여야 합니다. HTML, 로그인 화면, 404는 통과가 아닙니다.

```bash
curl --fail --silent --show-error --max-time 10 \
  https://mission-critical.site/petclinic/api/health/database
```

4. 그다음 인프라의 API 외부 검사 PR을 적용합니다. Route 53 검사 → 버지니아 북부 CloudWatch → 같은 리전 SNS → Amazon Q → Slack 순서입니다. DNS 전환이나 DR 실행은 하지 않습니다.
5. 정상/장애/복구 응답 검사는 임시 DB에서 합니다. PROD DB를 끄는 훈련은 별도로 합의해야 합니다.

## 어떻게 검증했나요?

- Java 21에서 `DatabaseHealthControllerTests`, `DatabaseHealthSecurityTests` 4개 테스트 통과. 빈 테이블, 데이터 비노출·비변경, 성공 뒤 테이블 오류, 인증을 켰을 때 공개 범위 확인.
- 동일 소스로 JAR 패키징 성공.
- 로컬 임시 PostgreSQL 16과 WAS를 연결해 실제 DB 정상 200 → 중단 503 → 재시작 후 200, 응답의 `no-store`를 확인했습니다.
- 기존 CI는 PostgreSQL을 시작했지만 WAS에 DB 환경 변수를 전달하지 않아 기본 H2를 사용했습니다. 이번 PR에서 CI의 WAS를 임시 PostgreSQL 네트워크에 연결하고 정상 → DB 중단 → 복구 응답 검사를 추가합니다. 운영 DB에는 연결하지 않습니다.
- 운영 이미지 배포와 외부 도메인의 새 API 응답, Slack 도착은 아직 검증하지 않았습니다. 이 PR 작성 중 병합·apply는 하지 않습니다.

## 재검토에서 보완한 운영 영향

외부 검사 요청도 EKS의 WAS가 사용하는 진료용 DB 연결 풀을 사용한다. DB 응답이 느려졌을 때 검사 요청이 겹쳐 연결 대기를 늘리지 않도록 WAS 프로세스마다 동시에 한 검사만 DB를 조회한다. 이미 검사 중이면 다음 검사는 503을 반환한다. 따라서 이 경로의 실패는 DB 자체 고장뿐 아니라 연결 지연·검사 중첩도 포함하며 담당자가 원인을 확인해야 한다.

SQL 실행 제한은 1초지만 연결을 빌리는 대기 시간은 기존 Hikari 설정을 따른다. 이번 변경으로 진료 API 전체의 연결 대기 시간을 임의로 바꾸지 않는다. CI의 1초 연결 대기는 임시 PostgreSQL 단절 시험용이다.

Docker 이미지 빌드가 단위 테스트를 건너뛰므로 GitHub Actions에 공개 GET 허용·기존 API 인증 유지·개인정보 미노출·동시 검사 제한 테스트를 추가했다. 기존 임시 PostgreSQL의 정상 → 중단 → 복구 검사는 그대로 유지한다. CI는 PROD RDS를 중단하지 않는다.

INFRA #155의 `api_external_check_ready`는 기본 false다. 이 PR 병합만으로 켜지지 않는다. Kubernetes 담당자가 새 WAS 이미지를 활성 Blue/Green 대상에 배포하고 외부 경로의 정상 응답을 확인한 뒤 인프라 담당자가 true로 변경해 plan한다. 자동 DR이나 진료 데이터 쓰기는 추가하지 않는다.
