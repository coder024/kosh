package io.kosh.assistant;

import io.kosh.auth.CurrentUser;
import io.kosh.common.KoshProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AssistantController {

    private final AssistantService assistant;
    private final CurrentUser currentUser;
    private final KoshProperties props;

    public AssistantController(AssistantService assistant, CurrentUser currentUser, KoshProperties props) {
        this.assistant = assistant;
        this.currentUser = currentUser;
        this.props = props;
    }

    public record Ask(@NotNull @Size(max = 500) String message) {}

    @PostMapping("/v1/assistant/messages")
    public AssistantService.Reply ask(@Valid @RequestBody Ask body) {
        return assistant.answer(currentUser.merchantId(), body.message());
    }

    public record Config(boolean munimConnected, String munimUrl) {}

    @GetMapping("/v1/assistant/config")
    public Config config() {
        return new Config(props.munim().configured(), props.munim().configured() ? props.munim().url() : null);
    }
}
