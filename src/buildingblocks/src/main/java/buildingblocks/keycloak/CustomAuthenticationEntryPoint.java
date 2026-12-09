package buildingblocks.keycloak;

import buildingblocks.utils.jsonconverter.JsonConverterUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;

@Component
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {

  private final Logger logger;

  public CustomAuthenticationEntryPoint(Logger logger) {
    this.logger = logger;
  }

  @Override
  public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException)
    throws IOException {

    ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(
      getStatus(authException),
      authException.getMessage()
    );

    problemDetail.setTitle(authException.getClass().getSimpleName());
    problemDetail.setDetail(authException.getMessage());
    problemDetail.setType(URI.create("https://problems/" + authException.getClass().getSimpleName().toLowerCase()));
    problemDetail.setProperty("timestamp", Instant.now().toString());
    problemDetail.setInstance(URI.create(request.getRequestURI()));
    response.setStatus(getStatus(authException).value());
    response.setHeader("WWW-Authenticate", "Bearer");
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write(JsonConverterUtils.serializeObject(problemDetail));

    // Log structured error details
    logger.atWarn().addKeyValue("details", JsonConverterUtils.serializeObject(problemDetail)).log("Request rejected: authentication failed.");
  }

  /**
   * Every authentication failure is a 401: a missing token surfaces as {@link InsufficientAuthenticationException},
   * an invalid, expired or wrongly signed one as an {@code InvalidBearerTokenException}. A valid token that lacks the
   * required authority is a 403, produced by the access-denied handling, not by this entry point.
   */
  static HttpStatus getStatus(AuthenticationException exception) {
    return HttpStatus.UNAUTHORIZED;
  }
}
