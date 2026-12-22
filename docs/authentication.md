# 로그인 구현과 세션 정책

빳대리는 이메일과 비밀번호로 로그인한다. **액세스 토큰은 발급 후 15분, 로그인 세션은 최초 로그인 후 최대 14일** 동안 유효하다. 세션이 살아 있으면 앱이 액세스 토큰을 자동으로 재발급하므로 사용자는 계속 로그인한 상태로 서비스를 이용할 수 있다.

## 로그인부터 만료까지

1. **회원가입** — `/login` 화면에서 `POST /api/v1/auth/signup`으로 이메일, 비밀번호, 닉네임을 보낸다. 서버는 이메일 앞뒤 공백을 제거하고 소문자로 바꾼 뒤 중복을 검사한다. 가입 비밀번호는 8자 이상이고 UTF-8 기준 최대 72바이트다. `users`에는 BCrypt로 해시한 비밀번호를 저장한다. 웹에서는 가입에 성공하면 같은 폼에서 로그인까지 이어서 요청한다. [계정 화면](../frontend/src/Account.vue) · [인증 서비스](../backend/src/main/java/com/bbatdaeri/backend/auth/service/AuthService.java)
2. **로그인** — `POST /api/v1/auth/login`이 비밀번호를 확인하고 `planner_sessions`에 새 세션을 만든다. DB에는 사용자 ID, 리프레시 토큰의 해시, 만료 시각을 저장한다. 응답 본문에는 사용자 정보, 액세스 JWT, `expiresIn: 900`을 담고, 리프레시 토큰은 `Set-Cookie`로 전달한다. Vue의 Pinia 스토어는 사용자 정보와 액세스 토큰을 메모리에 보관한다. [인증 컨트롤러](../backend/src/main/java/com/bbatdaeri/backend/auth/controller/AuthController.java) · [프런트엔드 스토어](../frontend/src/store.js)
3. **인증된 API 요청** — 앱은 `Authorization: Bearer <accessToken>` 헤더로 토큰을 보낸다. Spring Security 필터는 JWT 서명과 만료 시각을 검증하고 DB에서 세션과 계정이 유효한지 확인한다. 일정·피드백 등 개인 데이터에는 이렇게 확인한 사용자 ID로 소유권을 검사한다. [보안 설정](../backend/src/main/java/com/bbatdaeri/backend/config/SecurityConfig.java) · [JWT 서비스](../backend/src/main/java/com/bbatdaeri/backend/auth/service/JwtService.java)
4. **자동 갱신** — 액세스 토큰을 담은 일반 API 요청이 `401`을 받으면 앱이 `POST /api/v1/auth/refresh`를 호출한다. 서버는 리프레시 쿠키를 확인하고 새 액세스 토큰과 리프레시 쿠키를 발급한다. DB의 리프레시 토큰 해시가 교체되므로 이후에는 새 쿠키가 필요하다. 같은 탭에서 여러 요청이 동시에 갱신을 필요로 하면 하나의 갱신 요청을 공유한다. 갱신이 성공하면 원래 요청을 한 번 다시 보낸다. [프런트엔드 스토어](../frontend/src/store.js) · [세션 DB 쿼리](../backend/src/main/java/com/bbatdaeri/backend/auth/mapper/AuthMapper.java)
5. **새로고침과 만료** — 앱을 새로 열거나 새로고침하면 스토어가 먼저 리프레시 쿠키로 액세스 토큰을 재발급받고 `GET /api/v1/users/me`로 사용자 정보를 복원한다. 갱신이 `401`로 거절되면 스토어가 로그인 상태를 비운다. 로그인 상태가 없으면 인증이 필요한 화면으로 이동할 때 로그인 페이지로 안내한다. [프런트엔드 스토어](../frontend/src/store.js) · [라우터](../frontend/src/main.js)

## 정책과 구현상 효과

| 항목 | 현재 정책과 효과 |
| --- | --- |
| 액세스 토큰 | 15분으로 짧게 유지해 개별 토큰의 유효 기간을 제한한다. 로그인 세션이 유효하면 자동 갱신으로 사용 흐름을 이어간다. |
| 로그인 세션 | 최초 로그인 시각부터 14일이 고정 만료 기준이다. 갱신 응답의 쿠키에는 매번 `Max-Age=1209600`이 설정되지만, 서버가 확인하는 `planner_sessions.expires_at`은 최초 로그인 값으로 유지된다. 브라우저에 쿠키가 남아 있어도 서버 만료 이후에는 개인 API와 갱신 요청이 `401`을 반환한다. |
| 만료 표시 | 화면을 열어 둔 동안에는 기존 로그인 표시가 남을 수 있다. 다음 인증 API 요청이나 새로고침에서 세션 만료가 확인되면 표시가 바뀐다. 현재 정책은 마지막 사용 시각과 관계없이 최초 로그인 시각을 기준으로 한다. |
| 쿠키 보호 | `bbatdaeri_refresh`에 `HttpOnly`를 적용해 페이지 스크립트의 직접 읽기를 제한한다. `SameSite=Strict`는 같은 사이트에서 시작한 요청으로 전송 범위를 제한하고, `Path=/api/v1/auth`는 인증 경로에 쿠키가 전달되도록 한다. 로그인·갱신·로그아웃은 `Origin` 헤더가 있으면 요청 URL의 출처와 일치하는지 검사한다. |
| 로그아웃 | `POST /api/v1/auth/logout`은 현재 리프레시 쿠키에 해당하는 세션을 폐기하고 브라우저의 쿠키를 지운다. 해당 세션의 액세스 토큰도 즉시 거절된다. 다른 브라우저에서 로그인한 세션은 각자 유효 기간을 따른다. |
| 회원 탈퇴 | `DELETE /api/v1/users/me`는 계정을 비활성화하고 이메일·비밀번호 해시와 출퇴근 설정·채팅 기록을 정리한다. 모든 로그인 세션을 폐기하고 현재 브라우저의 쿠키를 지운다. 기존 일정과 피드백은 비활성화된 계정 ID에 연결해 둔다. |

## 로컬과 배포

- **로컬**은 `local` 프로필에서 HTTP로 쿠키를 사용할 수 있다. Vite가 브라우저에서 들어온 `/api` 요청을 `127.0.0.1:8080`의 백엔드로 전달한다. [Vite 설정](../frontend/vite.config.js) · [쿠키 설정](../backend/src/main/java/com/bbatdaeri/backend/auth/controller/RefreshCookie.java)
- **배포**에서 `local` 프로필을 끄면 리프레시 쿠키에 `Secure`가 붙는다. 브라우저는 HTTPS로 접속하고, 프런트엔드와 같은 출처의 `/api` 경로에서 백엔드로 연결되는 구성이 현재 코드에 맞는다. 프록시 뒤에서 서버가 공개 HTTPS 주소의 스킴과 호스트를 인식해야 `Origin` 검사도 통과한다. 15분과 14일의 만료 기준은 프로필과 관계없이 같다. [쿠키 설정](../backend/src/main/java/com/bbatdaeri/backend/auth/controller/RefreshCookie.java) · [Spring Boot 프록시 문서](https://docs.spring.io/spring-boot/3.5/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server)

## 로컬 확인 결과

임시 계정으로 로그인 응답의 `expiresIn: 900`, 재발급 성공, 재발급 전후 DB 만료 시각이 같은 것을 확인했다. 테스트 세션의 시작·만료 시각을 조정해 만료를 재현했을 때 내 정보 조회와 토큰 갱신 모두 `401`을 반환했다. 이 결과는 로컬 서버와 DB에서 확인했다.

요청·응답 형식은 [API 명세의 계정과 인증](api.md#계정과-인증)을 참고한다.
