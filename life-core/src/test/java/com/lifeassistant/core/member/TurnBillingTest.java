package com.lifeassistant.core.member;

import com.lifeassistant.common.error.BizException;
import com.lifeassistant.common.error.ErrorCode;
import com.lifeassistant.core.audit.CallRecorder;
import com.lifeassistant.core.conversation.TurnFlags;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 对话里的比价一轮扣一次：没扣成不放行，全都没查到退回。 */
class TurnBillingTest {

    private static final CallRecorder.Scope SCOPE = new CallRecorder.Scope(1L, "c1", "travel");
    private final TurnFlags flags = new TurnFlags();
    private final CreditService credits = mock(CreditService.class);
    private final TurnBilling billing = new TurnBilling(flags, credits);
    private final CreditService.Charge charge = new CreditService.Charge(9L, 1L, CreditService.COMPARE, 15, 0, 85, 0);

    @BeforeEach
    void newTurn() {
        flags.start("c1", "比一下机票和酒店");
    }

    private <T> T inTurn(java.util.function.Supplier<T> body) {
        return CallRecorder.NOOP.withScope(SCOPE, body);
    }

    @Test
    void notEnoughCreditsBlocksEveryRetryInTheSameTurn() {
        when(credits.spend(anyLong(), anyString(), anyString(), anyBoolean()))
                .thenThrow(new BizException(ErrorCode.CREDIT_NOT_ENOUGH, "积分不够了"));
        assertThat(inTurn(billing::compare)).isEqualTo("积分不够了");
        // 同一轮再调一次：还要查余额，不能直接放行
        assertThat(inTurn(billing::compare)).isEqualTo("积分不够了");
        verify(credits, times(2)).spend(anyLong(), anyString(), anyString(), anyBoolean());
    }

    @Test
    void chargesOncePerTurnAndKeepsItWhenSomethingWasFound() {
        when(credits.spend(anyLong(), anyString(), anyString(), anyBoolean())).thenReturn(charge);
        assertThat(inTurn(billing::compare)).isNull();
        assertThat(inTurn(billing::compare)).isNull();
        inTurn(() -> { billing.compareFinished(false); return null; });
        inTurn(() -> { billing.compareFinished(true); return null; });
        verify(credits, times(1)).spend(anyLong(), anyString(), anyString(), anyBoolean());
        verify(credits, never()).refund(any());
    }

    @Test
    void refundsWhenNothingWasFoundAndChargesAgainNextTime() {
        when(credits.spend(anyLong(), anyString(), anyString(), anyBoolean())).thenReturn(charge);
        assertThat(inTurn(billing::compare)).isNull();
        inTurn(() -> { billing.compareFinished(false); return null; });
        verify(credits).refund(charge);
        // 退回后再比价重新扣
        assertThat(inTurn(billing::compare)).isNull();
        verify(credits, times(2)).spend(anyLong(), anyString(), anyString(), anyBoolean());
    }

    @Test
    void outsideAConversationNothingIsCharged() {
        assertThat(billing.compare()).isNull();
        billing.compareFinished(false);
        verify(credits, never()).spend(anyLong(), anyString(), anyString(), anyBoolean());
    }
}
