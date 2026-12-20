package com.aicreationcredits.exception;

import com.aicreationcredits.common.Result;
import lombok.extern.slf4j.Slf4j;
import com.aicreationcredits.interceptor.TrafficInterceptor;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import javax.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@Slf4j
@RestControllerAdvice
public class WebExceptionAdvice {

    @ExceptionHandler(CommunityException.class)
    public Result<Void> communityError(CommunityException e) {
        return Result.fail(e.getMessage());
    }

    @ExceptionHandler(CreditActivityValidationException.class)
    public ResponseEntity<Result<Void>> handleCreditActivityValidation(CreditActivityValidationException e) {
        return ResponseEntity.badRequest().body(Result.fail(e.getMessage()));
    }

    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<Void> handleRestClientException(RestClientException e) {
        log.warn("上游服务请求失败", e);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<Void> handleInvalidBody() {
        return Result.fail("请求参数格式不正确");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleUploadLimit(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Result.fail("单张图片不能超过 10 MB"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public Result<Void> handleDependency(RuntimeException e, HttpServletRequest request) {
        if (TrafficInterceptor.dependencyFailed(request)) {
            log.warn("请求依赖异常，path={}", request.getRequestURI(), e);
            return Result.fail("服务暂不可用，请稍后重试");
        }
        return handleRuntimeException(e);
    }

    @ExceptionHandler(RuntimeException.class)
    public Result<Void> handleRuntimeException(RuntimeException e) {
        log.error(e.toString(), e);
        return Result.fail("服务器异常");
    }
}
