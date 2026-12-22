# 빳대리 MVP API 명세서

빳대리 MVP의 계정·추천 요청·피드백 CRUD와 퇴근 추천, 주말 AI 채팅, 일정 확정·완료에 필요한 API를 정리한다.

## 공통 규약

- 기본 경로는 `/api/v1`이다. 본문은 JSON, 시각은 오프셋이 포함된 ISO 8601, 소요시간은 분, 금액은 원 단위다.
- 가입·로그인을 제외한 개인 API는 로그인 계정의 소유권을 검증한다. 일반 요청은 `Authorization: Bearer <accessToken>`을, 토큰 재발급과 로그아웃은 리프레시 쿠키를 사용한다.
- 일정의 상태는 `DRAFT → CONFIRMED → COMPLETED`다. `requestId`는 추천 요청, `planId`는 추천·수정안의 개별 버전을 가리킨다.

## 계정과 인증

| 메서드 | 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| POST | `/auth/signup` | `email`, `password`, `nickname` | 201 · `userId`, `nickname` |
| POST | `/auth/login` | `email`, `password` | 200 · 토큰, 만료 시간, 사용자 정보. 리프레시 쿠키 설정 |
| POST | `/auth/refresh` | 리프레시 쿠키 | 200 · 새 액세스 토큰과 만료 시간 |
| POST | `/auth/logout` | 리프레시 쿠키 | 204 · 현재 세션 종료 및 쿠키 해제 |
| GET | `/users/me` | 본인 계정 | 200 · `userId`, `nickname` |
| PATCH | `/users/me` | 변경할 `nickname` | 200 · 변경된 사용자 정보 |
| DELETE | `/users/me` | 본인 계정 | 204 · 탈퇴 처리 및 해당 계정의 세션 종료 |

현재 인증은 이메일과 비밀번호를 사용한다. 로그인 흐름, 세션 만료, 탈퇴 후 데이터 처리 기준은 [로그인 구현과 세션 정책](authentication.md)을 참고한다.

## 추천 요청 CRUD

| 메서드 | 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| POST | `/plan-requests` | `contextType`과 추천 조건 | 201 · `requestId`, `state`, `outcome`, `plan` |
| GET | `/plan-requests` | 선택 `state`, `cursor`, `limit` | 200 · 내 일정 `items`, `nextCursor`. 기본은 확정·완료 일정 |
| GET | `/plan-requests/{requestId}` | 본인 추천 요청 ID | 200 · 최근 추천, 확정 버전, 완료 상태와 피드백 |
| PATCH | `/plan-requests/{requestId}` | 확정 전 퇴근 요청의 변경 조건과 계산에 필요한 좌표 | 200 · 갱신된 조건과 새 추천 버전 또는 후보 없음 결과 |
| DELETE | `/plan-requests/{requestId}` | 본인 요청 ID와 현재 상태 `expectedState` (`DRAFT` 기본값, `CONFIRMED`, `COMPLETED`) | 204 · 일정 삭제 |
| PUT | `/plan-requests/{requestId}/draft` | 등록할 추천 버전 `planId` | 204 · 선택한 버전을 월간 충전 기록의 초안으로 저장 |

`GET /plan-requests?state=DRAFT`는 월간 충전 기록에 등록한 초안만 반환한다. 목록의 `draftRegistered`로 등록 여부를 확인할 수 있다. 등록 전에도 추천 요청의 상세와 버전은 조회할 수 있다. 상세 응답의 `savedDraft`에는 등록한 코스와 해당 버전의 추천 조건을 담는다.

- **퇴근 ****`AFTER_WORK`** — `fatigueLevel`과 출발 좌표 `origin`이 필수다. 귀가 좌표 `returnTo`, 방문 시각 `visitAt`, `transport`, 시간 상한 `availableMinutes`, 예산 `budgetLimitKrw`를 선택으로 받는다. 피로도는 `LOW`, `MEDIUM`, `HIGH`이며 `HIGH`가 가장 피로하다. 시각 생략 시 서버의 현재 시각을 사용한다. 귀가 좌표가 있으면 추가 이동시간과 예상 귀가 시각을 계산한다.
- **주말 ****`WEEKEND`** — 요청을 만들고 발급된 ID로 채팅을 시작한다. 지역과 방문 시각은 채팅에서 받는다.
- **공통 응답** — `outcome`은 `PLAN_READY`, `NO_MATCH`, `AWAITING_MESSAGE` 중 하나다. `plan`에는 `planId`, `parentPlanId`, `summary`, `totalMinutes`, `extraTravelMinutes`, `returnTravelMinutes`, `estimatedHomeAt`, `estimatedCostKrw`, `steps[]`가 있다. 스텝에는 `stepNo`, `placeId`, 장소명·카테고리·좌표, 도착·출발 시각, 이동시간과 추천 이유를 담는다. 귀가·비용 정보가 없거나 확인하지 못한 필드는 `null`이다.

## AI 채팅·일정 확정·완료

이 절과 피드백 절의 하위 경로는 모두 `/plan-requests/{requestId}` 뒤에 붙인다.

| 메서드 | 하위 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| POST | `/messages` | `text`. 퇴근 수정 시 `basePlanId`, `origin`, 필요 시 `returnTo` | 200 · `requestId`, `outcome`, `answer`, `missingFields`, `plan` |
| PUT | `/confirmation` | 선택한 `planId`, 현재 확정 버전 `expectedPlanId`(최초는 `null`) | 200 · `state`와 `confirmation`. 완료 후에는 변경 불가 |
| DELETE | `/confirmation` | 현재 확정 버전 `expectedPlanId` 쿼리 파라미터 | 204 · 확정을 취소하고 초안으로 복귀. 완료한 일정은 409 |
| PUT | `/completion` | 현재 확정된 `planId` | 200 · `COMPLETED`와 `confirmation`. 서버가 완료 시각 기록 |
| DELETE | `/completion` | 현재 완료 시각 `expectedCompletedAt` 쿼리 파라미터 | 204 · 확정 상태로 복귀. 같은 확정 버전을 다시 완료하면 저장된 후기가 표시됨 |

채팅은 정보가 부족하면 `NEEDS_INPUT`, 일정 생성 시 `PLAN_READY`, 유효 후보가 없으면 `NO_MATCH`를 반환한다. 조건 수정 결과는 새 일정 버전으로 저장하고, 사용자 확정 전까지 기존 확정이 유지된다. `confirmation`은 `planId`, `confirmedAt`, `completedAt`을 반환한다. 주말 MVP 범위는 채팅 추천까지다.

## 피드백 CRUD

| 메서드 | 하위 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| PUT | `/feedback` | 완료 일정에 `satisfaction`(1~5), 선택 `comment` | 200 · 최초 설문 한 건 저장. 동일 재전송은 기존 결과 반환 |
| GET | `/feedback` | 본인 완료 일정 | 200 · 현재 피드백 |
| PATCH | `/feedback` | 변경할 `satisfaction` 또는 `comment` | 200 · 수정된 피드백 |
| DELETE | `/feedback` | 본인 완료 일정 | 204 · 피드백 삭제. 삭제 후 다시 제출 가능 |

피드백 객체는 `satisfaction`, `comment`, `submittedAt`을 반환한다. 1~5점 척도는 초안이다.

## 장소 조회

| 메서드 | 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| GET | `/places/{placeId}` | 추천 결과에 포함된 자체 장소 ID | 200 · 장소명, 카테고리, 좌표, 운영시간·휴무, 검수일 |

장소 등록·수정·삭제는 수집 배치와 운영 절차에서 처리한다. 카카오 로컬 응답은 실시간 검색 화면용이며 자체 장소 DB, 일정, 재사용 캐시, 운영 로그 및 외부 LLM 요청에 넣지 않는다. 정확한 출발·귀가 좌표는 경로 계산 중에만 사용한다.

## 오류와 중복 요청

오류 형식은 `{ code, message, traceId }`다.

| 상태 | 대표 상황 |
| --- | --- |
| 400 | 입력 누락, 타입·범위 오류 |
| 401 | 미로그인, 유효하지 않은 토큰 또는 인증 실패 |
| 404 | 리소스가 없거나 다른 계정 소유 |
| 409 | 이메일 중복, 확정 버전 충돌, 지원하지 않는 상태·흐름, 최초 제출 API로 기존 설문 변경 시도 |
| 503 | 경로·AI·데이터 연동 오류. 기존 추천과 확정 상태 유지 |

추천 생성·조건 수정·채팅처럼 새 버전이 생기는 요청에는 `Idempotency-Key`를 붙인다. 같은 계정과 경로에서 동일 입력과 키를 재전송하면 기존 결과를 반환한다. 동일 키로 다른 입력을 보내면 `409`다.

관련 자료는 [빳대리 서비스 요구사항 정의서](requirements.md)와 [빳대리 MVP ERD 설계 초안](erd.md)에서 확인할 수 있다.

[Notion 원본](https://app.notion.com/p/432ce67381ff81619d8adb094b0ff4a6)
