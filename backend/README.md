# 빳대리 백엔드

Java 21, Spring Boot MVC, Spring Security, MyBatis, MySQL, Flyway를 사용합니다. [API 명세](../docs/api.md)의 이메일 계정과 JWT, 코스 추천·채팅, 확정·완료, 피드백과 장소 조회를 제공합니다.

## MVC 패키지

```text
src/main/java/com/bbatdaeri/backend/
  config/             SecurityFilterChain, OpenAPI 설정
  error/              API 오류 형식과 예외 매핑
  web/                요청 추적 ID
  auth/               계정, JWT 및 리프레시 세션
  plan/               추천 요청, 채팅, 버전·확정·피드백
  place/
    controller/       REST 요청과 응답
    service/          장소 상세 조회와 읽기 트랜잭션
    mapper/           MyBatis DAO와 SQL
    model/            장소와 운영시간 데이터
    dto/              장소 상세 응답
```

## 로컬 실행

JDK 21을 `JAVA_HOME`에 설정합니다. Maven Wrapper가 필요한 Maven 배포본을 첫 실행 때 내려받습니다. `backend`에서 처음 한 번만 `.env.example`을 `.env`로 복사하고 값을 채웁니다.

```powershell
Copy-Item .env.example .env
notepad .env
```

`.env`는 `KEY=value` 형식으로 작성합니다. Docker Compose와 Spring Boot의 `local` 프로필이 같은 파일을 읽으며, 현재 PowerShell에 이미 설정한 환경 변수는 파일의 같은 키보다 우선합니다. 기존 MySQL 볼륨을 사용 중이면 처음 만들 때 사용한 DB 비밀번호를 적습니다. `.env`는 Git에서 제외됩니다.

Docker Desktop이 실행 중인 상태에서 `backend`에서 실행합니다.

```powershell
docker compose up -d --wait
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local' '-Dspring-boot.run.arguments=--spring.config.location=classpath:/'
```

- 서버 기본 주소는 `127.0.0.1:8080`입니다. `GET /actuator/health`로 서버와 DB 상태를 확인합니다.
- `local`은 별도 개발용 DB에 예시 장소 3개를 적재합니다.
- 기존 MySQL을 사용할 경우 별도 개발 스키마를 만들고 `BBATDAERI_DB_URL`, `BBATDAERI_DB_USER`, `BBATDAERI_DB_PASSWORD`를 설정합니다. 날짜·시각은 UTC 연결 설정을 사용하고, 장소의 영업시간 규칙은 현지 날짜와 분으로 관리합니다.
- `GET /api/v1/places/{placeId}`는 로그인이 필요한 API입니다. 비인증 상태로 호출하면 `401 AUTH_REQUIRED`를 반환합니다.

## Swagger UI

서버를 `local` 프로필로 실행하면 [Swagger UI](http://127.0.0.1:8080/swagger-ui.html)와 [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs)을 열 수 있습니다. 기본 포트를 바꿨다면 주소에도 같은 포트를 사용합니다.

1. **인증**에서 `POST /api/v1/auth/signup`과 `POST /api/v1/auth/login`을 실행합니다. 가입 예시 이메일을 이미 썼다면 새 이메일을 입력합니다. 로그인 응답의 `accessToken` 값만 **Authorize**에 붙여넣습니다.
2. **코스 추천·채팅·확정**에서 `POST /api/v1/plan-requests`의 **퇴근 추천** 예시를 실행합니다. 응답의 `requestId`와 `plan.planId`를 복사합니다. 다른 요청을 시작할 때는 새 `Idempotency-Key`를 쓰고, 동일 요청을 재전송할 때는 기존 키를 다시 씁니다.
3. 선택적으로 `POST /api/v1/plan-requests/{requestId}/messages`의 **퇴근 코스 수정** 예시에서 `basePlanId`를 바꿔 실행합니다. 응답에 새 `planId`가 나옵니다. 최초 추천이나 수정안 중 하나를 골라 `PUT /confirmation`에 넣고, 최초 확정의 `expectedPlanId`는 `null`로 보냅니다. 다른 버전으로 다시 확정할 때는 현재 확정한 ID를 `expectedPlanId`에 넣습니다.
4. 같은 요청의 `PUT /completion`에 확정한 `planId`를 보냅니다. **완료 피드백**에서 `PUT /feedback`에 `{"satisfaction":5,"comment":"좋았어요"}`를 보내고 GET·PATCH·DELETE로 이어서 확인할 수 있습니다.
5. 주말은 새 요청에서 **주말 채팅 시작** 예시를 실행한 뒤, 응답의 요청 ID로 **주말 코스 추천** 메시지를 보냅니다. 지역이나 방문일을 생략하면 챗봇이 필요한 값을 다시 묻습니다.
6. 같은 Swagger 탭에서 `POST /api/v1/auth/refresh`와 `POST /api/v1/auth/logout`을 브라우저가 보관한 리프레시 쿠키로 호출할 수 있습니다. 재발급한 액세스 토큰을 쓰려면 **Authorize** 값을 갱신합니다. 로그아웃하면 해당 세션에서 발급된 액세스 토큰도 사용할 수 없게 됩니다.

Swagger 예시는 성동구의 개발용 장소 데이터와 운영시간을 사용합니다. 외부 경로 API 없이 직선거리와 이동수단별 속도로 이동시간을 추정합니다. 확인된 가격 데이터가 없어서 예상비용은 `null`이며, 비용 상한은 조건으로 저장됩니다. 실시간 경로와 실제 장소 데이터는 별도 연동이 필요합니다.

## 전국 TourAPI 수집

공공데이터포털에서 **한국관광공사 국문 관광정보 서비스 GW** 활용 신청을 하고 일반 인증키 **Decoding** 값을 `backend/.env`의 `BBATDAERI_TOUR_API_KEY`에 넣습니다. MySQL이 실행 중일 때 `backend`에서 아래 명령을 실행합니다. [TourAPI 활용 신청 및 명세](https://www.data.go.kr/data/15101578/openapi.do)

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local,tour-import' '-Dspring-boot.run.arguments=--spring.config.location=classpath:/ --spring.main.web-application-type=none'
```

수집 명령은 API 서버를 열지 않고 작업 후 종료합니다. 기본값인 `BBATDAERI_TOUR_REGION=ALL`은 전국 음식점(39), 관광지(12), 문화시설(14)과 시군구 이름을 수집합니다. 부산만 수집하려면 `BBATDAERI_TOUR_REGION=26`, 성동구만 수집하려면 `BBATDAERI_TOUR_REGION=11200`을 사용합니다. 음식점만 실행하려면 `.env`에 `BBATDAERI_TOUR_CONTENT_TYPES=39`로 저장합니다. 로그에 처리 건수와 형식·지역 검증에서 제외한 건수가 표시됩니다. 지역별 추천은 적재된 장소를 기준으로 합니다. 같은 명령을 다시 실행하면 `TOUR_API + contentid`로 기존 장소를 갱신하며, 수동으로 등록한 운영시간과 체류시간은 보존합니다. 첫 수집은 목록 기반이라 신규 장소의 운영시간은 확인 필요로 표시됩니다.

추천 API를 실행한 뒤 Swagger에서 로그인하고 **코스 추천·채팅·확정 → POST /api/v1/plan-requests → 성동구 식사 한 곳** 예시를 선택합니다. `preferredCategories: ["FOOD"]`와 `maxStops: 1`은 퇴근 요청의 선택 필드이며, 근처에서 운영시간·시간 상한을 만족하는 음식점 한 곳을 추천합니다. 적재된 실제 후보가 있으면 예시 장소보다 우선하며, TourAPI 장소는 `tourapi-`로 시작하는 `placeId`를 갖습니다.

## 저장한 출퇴근 동선으로 식당 추천

전국 도시철도 역 초기 데이터는 Flyway로 적재합니다. 역 ID는 호선별 원본 역 번호를 기준으로 하며, 같은 번호를 쓰더라도 실제 호선이 다른 역 항목은 구분합니다. [공공데이터포털 전국도시철도역사정보표준데이터](https://www.data.go.kr/data/15013205/standard.do)

1. Swagger에서 로그인하고 **Authorize**에 JWT를 입력합니다.
2. `GET /api/v1/stops?query=성수`와 `?query=뚝섬`으로 역 ID를 확인합니다. `PUT /api/v1/users/me/commute`의 예시로 회사·집 근처 역과 이동수단을 저장합니다. `GET /api/v1/users/me/commute`에서 다시 조회합니다.
3. `POST /api/v1/plan-requests`에서 **저장 동선으로 식당 한 곳** 예시를 실행합니다. 새 `Idempotency-Key`를 사용합니다. 좌표를 생략하면 저장한 회사·집 근처 역 좌표를 사용합니다. 명시한 좌표는 해당 요청에 우선합니다.
4. 같은 예시를 `POST /api/v1/plan-requests/walking-preview`에서 실행하면 실제 TMAP 도보 구간을 조회합니다.

`FOOD`는 음식점과 카페를 포함합니다. `RESTAURANT`와 `CAFE`는 TourAPI 상세 분류에서 확인된 곳에 적용합니다. 기존 TourAPI 장소 데이터는 마이그레이션 후 음식점 수집을 다시 실행해야 세부 분류가 채워집니다. 저장한 `avoidCategory`는 퇴근 추천과 도보 미리보기에 적용합니다.

## TMAP 도보 경로 미리보기

보행자 경로안내 권한이 있는 TMAP 앱 키를 `backend/.env`에 `BBATDAERI_TMAP_APP_KEY=발급받은_앱키`로 설정하고 로컬 백엔드를 다시 시작합니다. [TMAP API 가이드](https://tmapapi.tmapmobility.com/main.html)

1. Swagger에서 로그인하고 **Authorize**에 JWT를 입력합니다.
2. **코스 추천·채팅·확정 → POST /api/v1/plan-requests/walking-preview**의 **출발지 → 음식점 → 집** 예시를 실행합니다. `origin`과 `returnTo`를 지도에서 확인한 좌표로 바꿀 수 있습니다.
3. `provider: TMAP`, `outcome: PLAN_READY`일 때 `legs[].walkSeconds`와 `distanceMeters`에 출발지→장소, 장소→집의 실제 경로 응답이 표시됩니다. `totalWalkingSeconds`는 경유 도보 합계, `directWalkingSeconds`는 직행 도보 시간, `extraWalkingSeconds`는 둘의 차이입니다. `totalMinutes`에는 체류시간도 포함됩니다.

미리보기는 추천 후보의 운영시간과 가용시간을 실제 도보 시간으로 다시 검사합니다. 입력 좌표와 공급처 응답을 DB에 저장하지 않으며, 기존 일정 저장 API는 자체 추정 시간을 저장합니다. 키 미설정이나 공급처 오류는 `503`, 조건을 충족하는 후보가 없으면 `NO_MATCH`입니다. [TMAP API 약관](https://tmapapi.tmapmobility.com/terms.html)

## 일정 버전·채팅·월간 기록

1. Swagger에서 로그인하고 **Authorize**에 JWT를 입력합니다. `POST /api/v1/plan-requests`로 음식점과 문화 장소가 있는 일정을 생성합니다.
2. `POST /api/v1/plan-requests/{requestId}/messages`에서 **식당만 교체하고 나머지 유지** 예시를 선택합니다. `basePlanId`에 수정할 버전의 ID를 입력합니다. 방문 순번을 직접 지정하려면 `POST /api/v1/plan-requests/{requestId}/steps/{stepNo}/swap`을 사용합니다.
3. `GET /api/v1/plan-requests/{requestId}/versions`에서 버전과 원본 ID를 확인하고, `/versions/{planId}`로 기존 장소와 수정된 장소를 비교합니다. `GET /api/v1/chats`에서 채팅 목록을, `GET /api/v1/plan-requests/{requestId}/messages`에서 대화 내용을 조회합니다.
4. `PUT /api/v1/plan-requests/{requestId}/confirmation`에 수정 버전의 ID를 넣습니다. 이미 확정된 버전이 있으면 해당 ID를 `expectedPlanId`에 입력합니다. 같은 요청에서 `PUT /completion`으로 완료하고 `PUT /feedback`으로 후기를 저장합니다.
5. `GET /api/v1/calendar?month=YYYY-MM`에서 완료된 일정과 후기를 확인합니다. 월과 방문일의 기준은 한국 시간으로 계산한 완료일입니다.

## 채팅 모델 연결

모델 설정이 없는 로컬 실행에서는 한국어 예시 문장을 규칙으로 해석한 후 서버가 검증한 코스 중 우선순위가 높은 결과를 반환합니다. 실제 모델로 후보를 선택하려면 `BBATDAERI_CHAT_ENDPOINT`에 Chat Completions 호환 전체 URL을, `BBATDAERI_CHAT_MODEL`에 모델 ID를 지정하고, 인증이 필요하면 `BBATDAERI_CHAT_API_KEY`를 환경 변수로 설정합니다. 채팅 원문, 출발·귀가 좌표와 카카오 로컬 응답은 모델로 전송하지 않습니다.

## 영화·공연 회차 검증

### 키 없이 Swagger에서 확인

아래 명령은 내일 기준의 **검증용 가상 회차** 세 건을 임시 JSON으로 만듭니다. 실제 시간표를 등록할 때는 극장이나 공연장 공식 안내에서 확인한 값으로 같은 형식의 파일을 작성합니다.

```powershell
$day = (Get-Date).AddDays(1).ToString('yyyy-MM-dd')
$eventPath = Join-Path ([IO.Path]::GetTempPath()) 'bbatdaeri-event-sessions.json'
$env:BBATDAERI_EVENT_FILE = $eventPath.Replace('\', '/')
$venue = @{ id = 'swagger-seongsu'; name = '검증용 성수 관람장'; areaCode = 'SEOUL_SEONGDONG'; latitude = 37.5441; longitude = 127.0553 }
$rows = @(
  @{ eventId = "demo-movie-$day"; kind = 'MOVIE'; title = '검증용 영화'; venue = $venue; startsAt = "${day}T19:30:00+09:00"; endsAt = "${day}T20:30:00+09:00"; canceled = $false }
  @{ eventId = "demo-show-$day"; kind = 'PERFORMANCE'; title = '검증용 공연'; venue = $venue; startsAt = "${day}T18:05:00+09:00"; endsAt = "${day}T19:05:00+09:00"; canceled = $false }
  @{ eventId = "demo-canceled-$day"; kind = 'MOVIE'; title = '취소된 검증용 영화'; venue = $venue; startsAt = "${day}T20:00:00+09:00"; endsAt = "${day}T21:00:00+09:00"; canceled = $true }
)
[IO.File]::WriteAllText($eventPath, (ConvertTo-Json -InputObject $rows -Depth 5))
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local,event-import' '-Dspring-boot.run.arguments=--spring.config.location=classpath:/ --spring.main.web-application-type=none'
```

1. 같은 수집 명령을 두 번 실행한 뒤 백엔드를 시작하거나 이미 실행 중인 서버를 재시작합니다.
2. Swagger에서 로그인한 뒤 `GET /api/v1/event-sessions`에 `date`를 위에서 만든 날짜로, `areaCode`를 `SEOUL_SEONGDONG`으로 설정합니다. 검증용 영화와 공연은 각각 한 건씩 나오고 취소된 영화는 조회 결과에서 빠집니다.
3. `POST /api/v1/plan-requests`에서 **영화 회차와 식사** 예시를 선택합니다. `visitAt`의 날짜를 같은 날짜로 바꿔 18시에 출발하는 코스를 생성합니다. `eventSession.startsAt`에 19시 30분이 고정되는지 확인합니다. 식당 후보는 기존 TourAPI 수집 데이터에서 가져옵니다.
4. 같은 예시의 `MOVIE`를 `PERFORMANCE`로 바꾸고 새 `Idempotency-Key`로 요청합니다. 18시 5분 공연이 먼저 나오고 식사는 공연이 끝난 뒤에 배치됩니다. 영화 요청을 19시 31분 출발로 바꾸면 `NO_MATCH`입니다.
5. 추천을 받은 뒤 파일에서 해당 회차의 `canceled`를 `true`로 바꿔 다시 수집합니다. 기존 버전 상세에는 `eventSession.status: CANCELED`가 표시되고, 그 버전을 확정하면 `409 EVENT_SESSION_UNAVAILABLE`이 반환됩니다. 회차 시간을 변경할 때는 기존 회차를 취소하고 새 시작 시각의 회차를 추가합니다.

### 실제 공연 수집과 자동 갱신

`backend/.env`에 `BBATDAERI_KOPIS_API_KEY`를 넣으면 `local` 프로필의 API 서버가 시작 직후 백그라운드에서 공연을 수집합니다. 첫 수집이 끝난 뒤 영화·공연 화면에서 공연 회차를 조회할 수 있습니다. 즉시 수동 수집이 필요하면 아래 명령을 실행합니다. 기본 수집 범위는 한국 시간 기준 오늘부터 14일이며 `BBATDAERI_KOPIS_DAYS`로 1~31일을 지정할 수 있습니다. 목록·상세·시설 데이터를 연결하며, 시작 시간이 명확한 요일별 시간표만 회차로 펼칩니다. 날짜 예외나 시간이 불명확한 항목은 공식 시간표를 확인해 검수 파일로 등록할 수 있습니다. [KOPIS Open API 개발가이드](https://kopis.or.kr/upload/openApi/%EA%B3%B5%EC%97%B0%EC%98%88%EC%88%A0%ED%86%B5%ED%95%A9%EC%A0%84%EC%82%B0%EB%A7%9DOpenAPI%EA%B0%9C%EB%B0%9C%EA%B0%80%EC%9D%B4%EB%93%9C.pdf)

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local,kopis-import' '-Dspring-boot.run.arguments=--spring.config.location=classpath:/ --spring.main.web-application-type=none'
```

API 서버를 켜 두면 `.env`에 설정한 Spring cron으로 아래 작업을 한국 시간에 실행합니다. `local` 프로필의 KOPIS 갱신은 기본적으로 매일 04시 20분에 실행됩니다. cron 값 `-`는 정기 실행을 끕니다.

| 환경 변수 | 설정 예시 | 실행 |
| --- | --- | --- |
| `BBATDAERI_TOUR_CRON` | `0 0 3 * * SUN` | 매주 일요일 03시 TourAPI 수집. 전국 수집은 `BBATDAERI_TOUR_REGION=ALL` |
| `BBATDAERI_KOPIS_CRON` | `0 20 4 * * *` | 매일 04시 20분 KOPIS 수집 |
| `BBATDAERI_EVENT_FILE_CRON` | `0 30 5 * * *` | 매일 05시 30분 `BBATDAERI_EVENT_FILE`의 검수 회차 수집 |

같은 공급처·작품·장소·시작 시각은 기존 회차를 갱신합니다. KOPIS가 특정 공연이나 공연장 상세 조회에 400 또는 404를 반환하면 해당 공연의 기존 데이터를 유지하고 나머지 공연을 수집합니다. 목록 조회 등 수집 전체가 실패한 경우에도 마지막 저장 데이터를 유지합니다. 자동 수집 회차는 72시간 동안 갱신되지 않으면 조회와 추천에서 제외됩니다.

### MovieGlu 영화 상영시간 조회

홈의 메가박스 박스오피스와 영화·공연 화면의 KOFA 상영 시간표는 MovieGlu 키 없이 표시됩니다.

MovieGlu에서 한국 극장 데이터 조회 권한과 사용할 극장 ID를 확인합니다. `.env`에 `BBATDAERI_MOVIEGLU_CLIENT`, `BBATDAERI_MOVIEGLU_API_KEY`, `BBATDAERI_MOVIEGLU_AUTHORIZATION`(제공받은 `Basic …` 전체 값), `BBATDAERI_MOVIEGLU_TERRITORY`(기본 `KR`)를 설정합니다. `BBATDAERI_MOVIEGLU_CINEMAS`에는 극장 ID를 쉼표로 구분해 최대 5곳 입력합니다. 지역 필터에서 조회하려면 각 ID 뒤에 `:SEOUL_SEONGDONG`처럼 프로젝트에서 사용하는 실제 지역 코드를 붙입니다. [MovieGlu 시작 가이드](https://developer.movieglu.com/v2/api-index/quick-start-guide/)

서버를 재시작한 뒤 `GET /api/v1/event-sessions?date=YYYY-MM-DD&kind=MOVIE`로 조회합니다. 영화 회차 화면에서 설정한 극장들의 현재 상영시간을 실시간으로 읽습니다. 상영 시작은 공급처의 공지 시각이며 종료는 공급처 추정 시각입니다. 장르를 생략하면 공연과 영화가 함께 조회됩니다. 영화 데이터와 자격 증명은 요청마다 외부 서비스에서 조회·전송되며, 외부 회차를 로컬 DB에 저장하지 않습니다. 일정 추천에 사용할 영화는 기존 `BBATDAERI_EVENT_FILE` 경로로 검수한 회차를 적재합니다. 평가 계정은 공개 서비스에 사용하기 전에 공급처의 이용 조건을 확인하세요. [상영시간 API](https://developer.movieglu.com/v2/api-index/cinemashowtimes/) · [이용 조건](https://developer.movieglu.com/company/terms-of-use/)

## 테스트

```powershell
.\mvnw.cmd test
```

기본 테스트는 장소 API와 공통 오류 응답을 검증합니다. Flyway, 인증, 소유권, 중복 요청, 퇴근·주말 흐름, 피드백 CRUD를 검증하는 통합 테스트는 별도 테스트 DB에서 실행합니다. 테스트가 실제 데이터에 영향을 주지 않도록 통합 테스트 전에 접속 환경 변수를 테스트 스키마로 설정합니다.

```powershell
$env:BBATDAERI_MYSQL_TEST = 'true'
.\mvnw.cmd verify
Remove-Item Env:BBATDAERI_MYSQL_TEST
```

## 스키마 기준

- 추천 수정 버전과 확정 일정은 같은 추천 요청에 속하도록 복합 외래키로 검증합니다. 확정과 피드백은 요청당 한 건입니다.
- 일정 응답을 다시 구성할 수 있도록 `plans`에 요약·귀가 정보를, `plan_steps`에 추천 이유를 보강했습니다. 운영시간의 `weekday`는 월요일 1부터 일요일 7까지이며, 자정을 넘는 종료 시각은 1,440을 넘는 분으로 표현합니다.
- V2 마이그레이션은 기존 스키마에 이메일·비밀번호 해시, 리프레시 세션 폐기, 요청 상태, 멱등키를 추가합니다. 액세스 토큰은 15분, 리프레시 세션은 최초 로그인 후 14일 유효합니다. 탈퇴 시 이메일·비밀번호 해시를 지우고 세션을 폐기하며, 기존 일정과 피드백은 비활성화된 계정 ID에 연결해 둡니다.
