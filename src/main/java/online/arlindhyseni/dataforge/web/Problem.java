package online.arlindhyseni.dataforge.web;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** A mistake that people can understand and correct. The message is shown to them. */
public final class Problem extends RuntimeException {
    private final HttpStatus status;

    public Problem(HttpStatus status, String message) {
        super(message, null, false, false);
        this.status = status;
    }

    public static Problem badInput(String message) { return new Problem(HttpStatus.BAD_REQUEST, message); }
    public static Problem notFound() { return new Problem(HttpStatus.NOT_FOUND, "This does not exist any more."); }
    public static Problem conflict(String message) { return new Problem(HttpStatus.CONFLICT, message); }

    @RestControllerAdvice
    static class Answers {
        @ExceptionHandler
        ProblemDetail problem(Problem problem) { return ProblemDetail.forStatusAndDetail(problem.status, problem.getMessage()); }

        @ExceptionHandler
        ProblemDetail invalid(MethodArgumentNotValidException problem) {
            var field = problem.getBindingResult().getFieldError();
            return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, field == null ? "Please check what you wrote." : field.getField() + " " + field.getDefaultMessage() + ".");
        }

        @ExceptionHandler
        ProblemDetail tooBig(MaxUploadSizeExceededException problem) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "A file can have 5 MB."); }

        @ExceptionHandler
        ProblemDetail twice(DuplicateKeyException problem) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This already exists."); }
    }
}
