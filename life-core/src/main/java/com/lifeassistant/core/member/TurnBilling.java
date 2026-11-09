package com.lifeassistant.core.member;

import com.lifeassistant.common.error.BizException;
import com.lifeassistant.core.audit.CallRecorder;
import com.lifeassistant.core.conversation.TurnFlags;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 对话里按"事情"扣积分（工具里调用）：同一件事一轮只扣一次。
 * 规划新行程扣规划的价，改已有行程扣修改的价（同一轮已经扣过这个行程的规划就不再扣修改）；
 * 完整比价每轮扣一次：扣成功了这一轮后面的比价不再扣；这一轮的比价全都没查到结果时退回，下次比价重新扣。
 * 不在对话里调用（比如页面直接查）时不扣，页面那边自己扣。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TurnBilling {

    private final TurnFlags turnFlags;
    private final CreditService credits;

    /** AI 保存了行程（已经做完了才扣，余额不够允许透支）：created 为 true 是新建。 */
    public void tripSaved(long tripId, boolean created) {
        CallRecorder.Scope scope = CallRecorder.current();
        if (scope == null || scope.userId() == null || scope.conversationId() == null) {
            return;
        }
        String planKey = "plan:" + tripId;
        if (created) {
            if (turnFlags.once(planKey)) {
                charge(scope, CreditService.PLAN, "trip:" + tripId);
            }
        } else if (!turnFlags.done(planKey) && turnFlags.once("edit:" + tripId)) {
            charge(scope, CreditService.EDIT, "trip:" + tripId);
        }
    }

    /** 这一轮比价的扣费状态：charge 是扣成功的那笔（空表示还没扣成），running 是正在查的比价数，ok 表示有一次查到了结果 */
    private static final class CompareState {
        CreditService.Charge charge;
        int running;
        boolean ok;
    }

    /**
     * 对话里要做一次完整比价：这一轮还没扣成就扣，余额不够返回要转告用户的话（这时不去查）；扣过了或不用扣返回 null。
     * 返回 null 后调用方查完必须调 compareFinished。
     */
    public String compare() {
        CallRecorder.Scope scope = CallRecorder.current();
        CompareState s = scope == null || scope.userId() == null ? null : turnFlags.attr("compare", CompareState::new);
        if (s == null) {
            return null;
        }
        synchronized (s) {
            if (s.charge == null) {
                try {
                    s.charge = credits.spend(scope.userId(), CreditService.COMPARE, scope.conversationId(), false);
                } catch (BizException e) {
                    return e.getMessage();
                }
            }
            s.running++;
            return null;
        }
    }

    /**
     * 一次比价查完了：ok 表示查到了结果。这一轮正在查的都结束、而且没有一次查到结果时，把比价的积分退回（下次比价重新扣）；
     * 部分平台没查到但有结果的算查到了。
     */
    public void compareFinished(boolean ok) {
        CompareState s = turnFlags.attr("compare", CompareState::new);
        if (s == null) {
            return;
        }
        synchronized (s) {
            if (s.running > 0) {
                s.running--;
            }
            s.ok |= ok;
            if (s.running == 0 && !s.ok && s.charge != null) {
                try {
                    credits.refund(s.charge);
                } catch (RuntimeException e) {
                    log.warn("退回比价积分失败 userId={}：{}", s.charge.userId(), e.getMessage());
                }
                s.charge = null;
            }
        }
    }

    private void charge(CallRecorder.Scope scope, String feature, String ref) {
        try {
            credits.spend(scope.userId(), feature, ref, true);
        } catch (RuntimeException e) {
            // 扣费失败不影响已经保存好的行程
            log.warn("扣积分失败 userId={} feature={}：{}", scope.userId(), feature, e.getMessage());
        }
    }
}
