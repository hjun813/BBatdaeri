package com.bbatdaeri.backend.error;

import com.bbatdaeri.backend.place.service.PlaceNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> apiError(ApiException error, HttpServletRequest request) {
        return ResponseEntity.status(error.status()).body(ApiError.of(request, error.code(), error.getMessage()));
    }

    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ExceptionHandler({HttpMessageNotReadableException.class, ServletRequestBindingException.class,
            MethodArgumentTypeMismatchException.class})
    ApiError invalidInput(HttpServletRequest request) {
        return ApiError.of(request, "INVALID_INPUT", "요청 필드의 값과 형식을 확인해 주세요.");
    }

    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    ApiError dataUnavailable(HttpServletRequest request) {
        return ApiError.of(request, "DEPENDENCY_UNAVAILABLE", "데이터 연결이 일시적으로 불가능합니다.");
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    @ExceptionHandler(PlaceNotFoundException.class)
    ApiError placeNotFound(HttpServletRequest request) {
        return ApiError.of(request, "PLACE_NOT_FOUND", "장소를 찾을 수 없습니다.");
    }
}
