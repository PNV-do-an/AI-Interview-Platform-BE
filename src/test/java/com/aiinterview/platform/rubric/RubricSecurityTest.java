package com.aiinterview.platform.rubric;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RubricSecurityTest {
    @Configuration @EnableMethodSecurity static class Config {
        @Bean RubricService service() { return mock(RubricService.class); }
        @Bean AdminRubricController controller(RubricService service) { return new AdminRubricController(service); }
    }
    @Test void allOperationsRequireAdmin() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var c = context.getBean(AdminRubricController.class);
            for (String role : new String[]{"ROLE_USER", "ROLE_STAFF"}) {
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user", "", AuthorityUtils.createAuthorityList(role)));
                assertThatThrownBy(c::list).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> c.get(QuestionArchetype.DEFINITION)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> c.update(QuestionArchetype.DEFINITION, RubricServiceTest.request(0))).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> c.initialize(QuestionArchetype.DEFINITION, RubricServiceTest.request(0))).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> c.preview(QuestionArchetype.DEFINITION, new RubricDefinition.Preview(java.util.Map.of()))).isInstanceOf(AccessDeniedException.class);
            }
            SecurityContextHolder.clearContext();
            assertThatThrownBy(c::list).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "", AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
            c.list(); c.get(QuestionArchetype.DEFINITION);
            c.update(QuestionArchetype.DEFINITION, RubricServiceTest.request(0));
            c.initialize(QuestionArchetype.DEFINITION, RubricServiceTest.request(0));
            c.preview(QuestionArchetype.DEFINITION, new RubricDefinition.Preview(java.util.Map.of()));
            verify(context.getBean(RubricService.class)).list();
        } finally { SecurityContextHolder.clearContext(); }
    }
}
