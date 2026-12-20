package io.kosh.assistant;

import io.kosh.common.KoshProperties;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Handoffs are decided before any data is read, so these need no database. */
class AssistantHandoffTest {

    private static AssistantService assistant(String munimUrl) {
        KoshProperties props = new KoshProperties(null, 0, null, null, null, null, null, null, null, null, null, null, null,
                new KoshProperties.Munim(munimUrl));
        return new AssistantService(null, null, props);
    }

    @Test
    void withoutMunimItSaysSoInsteadOfLinkingNowhere() {
        var r = assistant("").answer(UUID.randomUUID(), "Kabir was charged twice");
        assertThat(r.handoff()).isNull();
        assertThat(r.text()).contains("isn't connected");
    }

    @Test
    void linksToTheRightDeskWithTheQuestionEncoded() {
        var a = assistant("https://munim.example.com///");
        assertThat(a.answer(UUID.randomUUID(), "Kabir was charged twice & wants a refund").handoff().url())
                .isEqualTo("https://munim.example.com/?desk=support&ticket=Kabir+was+charged+twice+%26+wants+a+refund");
        assertThat(a.answer(UUID.randomUUID(), "payouts are slow, lots of errors in the logs").handoff().desk()).isEqualTo("oncall");
        assertThat(a.answer(UUID.randomUUID(), "please review this KYC document").handoff().desk()).isEqualTo("credit");
    }
}
