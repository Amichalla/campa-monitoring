package in.gov.campa.monitoring.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.logging.LoggedExceptions;

class ApiResponseTest {

    @Test
    void okWrapsDataWithSuccessEnvelope() {
        var r = ApiResponse.ok("payload");
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.getBody().success()).isTrue();
        assertThat(r.getBody().status()).isEqualTo(200);
        assertThat(r.getBody().data()).isEqualTo("payload");
        assertThat(r.getBody().timestamp()).isNotBlank();
    }

    @Test
    void okWithStatusKeepsStatus() {
        var r = ApiResponse.ok(1, HttpStatus.CREATED);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(r.getBody().message()).isEqualTo("Created successfully");
    }

    @Test
    void ofKeepsStatusAndHeadersAndTurnsNoContentIntoOk() {
        HttpHeaders h = new HttpHeaders();
        h.add("X-Test", "1");
        var accepted = ApiResponse.of(ResponseEntity.status(HttpStatus.ACCEPTED).headers(h).body("job"));
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(accepted.getHeaders().getFirst("X-Test")).isEqualTo("1");
        assertThat(accepted.getBody().data()).isEqualTo("job");

        var empty = ApiResponse.of(ResponseEntity.noContent().build());
        assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(empty.getBody().success()).isTrue();
    }

    @Test
    void failMapsKnownExceptions() {
        var notFound = ApiResponse.fail("X.m", ApiException.notFound("Package"));
        assertThat(notFound.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFound.getBody().success()).isFalse();
        assertThat(notFound.getBody().message()).isEqualTo("Package not found");

        assertThat(ApiResponse.fail("X.m", new AccessDeniedException("no")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ApiResponse.fail("X.m", new IllegalArgumentException("bad")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        var boom = ApiResponse.fail("X.m", new NullPointerException("npe"));
        assertThat(boom.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(boom.getBody().message()).contains("X.m");
        assertThat(boom.getBody().error().code()).isEqualTo("INTERNAL_SERVER_ERROR");
        assertThat(boom.getBody().error().exception()).isEqualTo("NullPointerException");
        assertThat(boom.getBody().error().method()).isEqualTo("X.m");
    }

    @Test
    void failReportsOriginMethodRecordedByServiceLayer() {
        var ex = new IllegalStateException("db down");
        LoggedExceptions.markFirst(ex, "PackageServiceImpl.load");
        var r = ApiResponse.fail("PackageController.list", ex);
        assertThat(r.getBody().error().method()).isEqualTo("PackageController.list");
        assertThat(r.getBody().error().origin()).isEqualTo("PackageServiceImpl.load");
    }

    @Test
    void successHasNoErrorBlock() {
        assertThat(ApiResponse.ok("x").getBody().error()).isNull();
    }
}
