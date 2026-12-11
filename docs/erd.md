# 빳대리 MVP ERD 설계 초안

로그인한 사용자의 퇴근 피로도 추천, AI 채팅을 통한 일정 수정, 주말 채팅 추천, 방문 후 피드백을 저장하기 위한 MVP 데이터 모델이다. 사용자 계정이 추천과 확정 일정, 피드백의 소유 단위다.

## ERD

```mermaid
erDiagram
    users ||--o{ planner_sessions : opens
    planner_sessions ||--o{ plan_requests : creates
    plan_requests ||--o{ plans : generates
    plans o|--o{ plans : revises
    plans ||--|{ plan_steps : contains
    places ||--o{ plan_steps : visits
    places ||--o{ place_hours : schedules
    plan_requests ||--o| plan_confirmations : confirms
    plans ||--o| plan_confirmations : selects
    plan_confirmations ||--o| plan_feedback : receives

    users {
        string user_id PK
        string nickname
        datetime created_at
    }
    planner_sessions {
        string session_id PK
        string user_id FK
        datetime created_at
        datetime expires_at
    }
    plan_requests {
        string request_id PK
        string session_id FK
        string context_type
        string fatigue_level "nullable"
        string area_code "nullable"
        datetime target_at "nullable"
        json constraints_json
    }
    plans {
        string plan_id PK
        string request_id FK
        string parent_plan_id FK "nullable"
        json constraints_snapshot
        int total_min
        int extra_travel_min "nullable"
        int estimated_cost "nullable"
        datetime created_at
    }
    plan_steps {
        string plan_id PK, FK
        int step_no PK
        string place_id FK
        datetime arrive_at
        datetime leave_at
        int travel_min_from_prev
    }
    places {
        string place_id PK
        string source_type
        string external_id
        string name
        string category
        decimal latitude
        decimal longitude
        int expected_stay_min
        datetime verified_at "nullable"
    }
    place_hours {
        string hours_id PK
        string place_id FK
        int weekday "nullable"
        date service_date "nullable"
        int start_minute "nullable"
        int end_minute "nullable"
        int last_entry_minute "nullable"
        boolean is_closed
    }
    plan_confirmations {
        string request_id PK, FK
        string plan_id FK
        datetime confirmed_at
        datetime completed_at "nullable"
    }
    plan_feedback {
        string request_id PK, FK
        int satisfaction
        string comment "nullable"
        datetime submitted_at
    }
```

## 테이블의 역할

| 테이블 | 저장하는 데이터 | 주요 관계와 제약 |
| --- | --- | --- |
| `users` | 사용자 계정 ID, 닉네임, 생성 시각 | 계정 하나에 로그인 세션이 여러 건 연결된다. 이메일·소셜 등 인증 방식이 확정되면 로그인 식별자와 인증 정보를 설계한다. |
| `planner_sessions` | 로그인한 계정의 `user_id`, 세션 생성·만료 시각 | `user_id`는 `users.user_id`를 참조하는 필수 외래키다. 한 로그인 세션에서 추천 요청을 여러 건 만들 수 있다. |
| `plan_requests` | 퇴근·주말 구분, 피로도, 방문 예정 시각, 지역, 시간·취향 등 정규화된 조건 | `context_type`은 `AFTER_WORK` 또는 `WEEKEND`. 퇴근 추천 생성에는 피로도가 필요하고, 주말은 피로도 없이 채팅으로 조건을 수집할 수 있다. |
| `plans` | 최초 추천과 AI 수정안, 생성 당시 조건, 총 소요시간, 추가 이동시간, 예상비용 | 수정 시 기존 행을 유지하고 같은 요청에 새 버전을 추가한다. `parent_plan_id`는 수정 대상 버전을 가리킨다. |
| `plan_steps` | 각 버전의 방문 순서, 장소 ID, 도착·출발 시각, 이전 구간 이동시간 | 복합 기본키 `(plan_id, step_no)`. 장소 한 곳도 스텝 한 행으로 표현한다. 계획 버전과 모든 스텝을 같은 트랜잭션으로 저장한다. |
| `places` | 재사용 가능한 장소의 이름, 종류, 좌표, 예상 체류시간, 출처와 검수 정보 | `UNIQUE (source_type, external_id)`. 직접 등록 장소에는 자체 외부 식별자를 부여한다. 출처 링크, 원본 갱신 시각과 추천 가능 상태도 구현 시 기록한다. |
| `place_hours` | 요일별 운영시간과 특정 날짜 예외, 입장 마감, 휴무 | 요일과 특정 날짜 중 하나를 지정한다. 하루에 운영 구간을 여러 개 등록할 수 있다. |
| `plan_confirmations` | 사용자가 선택한 버전, 확정 시각과 이용 완료 시각 | `request_id`가 기본키이므로 요청당 확정은 최대 한 건이다. 확정한 버전은 같은 요청에 속해야 한다. |
| `plan_feedback` | 완료한 일정에 대한 만족도, 선택 의견, 제출 시각 | `request_id`는 확정 기록을 참조하며 확정 건당 피드백 한 건을 허용한다. 완료 시각이 있는 경우에 제출할 수 있다. |

## 저장과 조회 규칙

- **계정 소유권** — 서버는 유효한 로그인 세션에서 사용자 ID를 확인하고, 추천 요청·확정 일정·피드백이 해당 계정 소유인지 검사한다. 로그인 세션이 만료돼도 기존 기록의 계정 연결은 유지해, 같은 계정으로 다시 로그인하면 이전 일정을 불러올 수 있다.
- **버전 소속의 무결성** — `plans(request_id, plan_id)`에 고유 키를 둔다. 확정 기록의 `(request_id, plan_id)`와 수정 버전의 `(request_id, parent_plan_id)`가 이 키를 참조하도록 해서 다른 요청의 일정을 선택하거나 수정하지 못하게 한다.
- **확정과 완료** — 같은 버전을 다시 확정하거나 같은 설문을 재전송하면 기존 결과를 반환한다. 방문 전에는 사용자 재확정으로 선택 버전을 바꿀 수 있다. 이용 완료 이후에는 확정된 버전을 고정해 설문이 연결된 일정이 바뀌지 않도록 한다.
- **운영시간 기준** — 지역 현지 시각을 기준으로 날짜별 예외를 정규 운영시간보다 먼저 적용한다. 운영시간은 해당 영업일 자정부터의 분 단위로 표현해 자정을 넘는 종료 시각을 담을 수 있다. 운영 구간이 없거나 검수되지 않은 경우에는 별도로 ‘확인 필요’로 처리한다.
- **추천 조회** — 지역이나 좌표 범위와 카테고리로 후보를 조회한 뒤 도착 시각, 이동시간, 일정 제약을 검증한다. AI는 검증된 자체 장소 ID만 사용한다. 저장된 일정은 `plan_confirmations → plans → plan_steps → places` 순서로 불러온다.
- **데이터 이용 제한** — 카카오 로컬 응답의 장소명·주소·좌표 등은 이 모델의 장소·일정에 저장하거나 외부 LLM에 보내지 않는다. 장소 마스터에는 저장과 재사용이 허용된 출처의 데이터만 적재한다. 지도 연결용 카카오 장소 ID·URL이 필요하면 별도 연결 정보로 관리한다.
- **개인정보** — 회사·집 주소와 정확한 출발·귀가 좌표는 이 초안의 영속 테이블에 두지 않는다. AI에 보낼 조건은 활동과 지역 등 추천에 필요한 항목으로 정규화한다.

## 구현 전에 확정할 항목

- **인증 방식** — 이메일 로그인과 소셜 로그인 중 제공할 방식을 확정하고, 그에 맞게 로그인 식별자, 인증 정보의 저장 방식과 세션 유효기간을 설계한다.
- **주말 이후 흐름** — 현재 요구사항은 채팅 추천까지다. 주말 확정과 설문을 추가하면 같은 요청·일정·확정 구조를 적용한다.
- **설문과 회차** — 만족도 척도와 응답 문항, 그리고 회차 기반 공연을 지원할 때 별도 `event_sessions`를 추가할지 결정한다. 날짜·시간이 고정된 회차는 요일별 운영시간과 구분한다.

[빳대리 서비스 요구사항 정의서](requirements.md)의 FR-01~09 및 NFR-03·04·06을 기준으로 작성했다.

[Notion 원본](https://app.notion.com/p/432ce67381ff81b3b62cc85e3589e7af)
