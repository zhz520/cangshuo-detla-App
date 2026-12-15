package cn.zhanxingge.club.feature.merchantworkbench

import cn.zhanxingge.club.core.network.body
import org.junit.Assert.*
import org.junit.Test

class IntakeEpochTest {
    @Test fun stopThenStartWithoutRenderingErasesOldDraftAndConfirmationImmediately() {
        val screen = IntakeEpoch(started = true)
        val turn = screen.value
        val draft = IntakeDraft().apply {
            name = "旧店"
            company = "旧的主体"
            credit = "ABC123"
            settlement = "旧的结算户"
            promo = "OLD88"
            initialized = true
            promoTouched = true
            delegate = true
            acknowledged = IntakeAgreementHashes("a".repeat(64), "b".repeat(64))
            confirmWithdrawal = true
        }
        var scrubbed = 0
        screen.attach(turn) { draft.retire(); scrubbed++ }

        screen.stop() // No Compose frame or dispose between lifecycle events.
        assertEquals(1, scrubbed)
        assertTrue(draft.retired)
        assertEquals(listOf("", "", "", "", ""), listOf(draft.name, draft.company, draft.credit, draft.settlement, draft.promo))
        assertFalse(draft.delegate)
        assertNull(draft.acknowledged)
        assertFalse(draft.confirmWithdrawal)
        assertFalse(draft.initialized)
        assertFalse(draft.promoTouched)
        screen.start()
        assertTrue(screen.foreground)
        assertTrue(screen.value > turn)
        assertFalse(screen.active(turn))
        draft.company = "迟到的键盘或旧回包"
        draft.confirmWithdrawal = true
        assertEquals("", draft.company)
        assertFalse(draft.confirmWithdrawal)
    }

    @Test fun consentRequiresExactlyTheCurrentServiceAndMandateHashes() {
        fun row(kind: String, digit: String) = body("kind" to kind, "sha256" to digit.repeat(64))
        val service = row("service", "a")
        val mandate = row("mandate", "b")
        val accepted = requireNotNull(templateHashes(listOf(service, mandate)))
        assertEquals(accepted, templateHashes(listOf(mandate, service)))
        assertNotEquals(accepted, templateHashes(listOf(row("service", "d"), mandate)))
        assertNotEquals(accepted, templateHashes(listOf(service, row("mandate", "c"))))
        assertNull(templateHashes(listOf(service)))
        assertNull(templateHashes(listOf(service, mandate, mandate)))
        assertNull(templateHashes(listOf(service, row("mandate", "x"))))
    }

    @Test fun aRefusedPickerCannotUndoManualEditWhileAnOlderEligibilityReadIsPending() {
        val screen = IntakeEpoch(started = true)
        val turn = screen.value
        val draft = IntakeDraft()
        screen.attach(turn) { draft.retire() }
        var pendingPicker = true
        val launch = { screen.active(turn) && !pendingPicker }
        val delayedEligibility: (String) -> Unit = { verifiedCode ->
            if (screen.active(turn) && !draft.promoTouched) draft.promo = verifiedCode
        }
        draft.promo = "MANUAL92"
        draft.promoTouched = true

        assertFalse(draft.startRecruitmentPicker(launch))
        delayedEligibility("OLD18")
        assertEquals("MANUAL92", draft.promo)
        assertTrue(draft.promoTouched)

        pendingPicker = false
        assertTrue(draft.startRecruitmentPicker(launch))
        assertEquals("MANUAL92", draft.promo) // Launch itself must not set a code or submit.
        delayedEligibility("FRESH72")
        assertEquals("FRESH72", draft.promo)

        screen.stop()
        screen.start()
        assertFalse(draft.startRecruitmentPicker(launch))
        delayedEligibility("EXPIRED01")
        assertEquals("", draft.promo)
    }

    @Test fun oldReplyAndLateDisposeCannotWriteOrEraseTheNextIntake() {
        val screen = IntakeEpoch(started = true)
        val old = screen.value
        val first = IntakeDraft()
        screen.attach(old) { first.retire() }
        var oldSideEffects = 0
        val oldReply = {
            if (screen.active(old)) {
                first.name = "已提交"
                oldSideEffects++
            }
        }
        screen.stop()
        screen.start()
        val next = screen.value
        val current = IntakeDraft().apply { name = "新的申请" }
        screen.attach(next) { current.retire() }
        oldReply()
        screen.detach(old)
        assertEquals(0, oldSideEffects)
        assertTrue(first.retired)
        assertEquals("", first.name)
        assertFalse(current.retired)
        assertEquals("新的申请", current.name)
        assertTrue(screen.active(next))
        screen.stop()
        assertEquals("", current.name)
        assertFalse(screen.active(next))
    }
}
