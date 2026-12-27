package org.perfettolab.foundation.contracts

import java.util.concurrent.CancellationException
import perfettolab.Json

internal data class RetainedEvidence(val receipt: EvidenceReceipt, val bytes: ByteArray) {
    fun verify() = require(bytes.size == receipt.byteCount && Json.sha256(bytes) == receipt.contentSha256) {
        "Retained evidence digest or byte count mismatch"
    }
}

internal class DiagnosticEligibility(contracts: List<FamilyContract>) {
    private val definitions = contracts.associateBy { it.id }

    init { require(definitions.size == contracts.size) }

    fun compose(
        plan: OperationPlan,
        inputs: Map<String, RetainedEvidence>,
        evaluators: Map<FamilyId, (Map<String, RetainedEvidence>) -> FamilyOutcome>
    ): DiagnosticReport {
        val receipts = verifiedReceipts(plan, inputs)
        require(evaluators.keys.all { family -> plan.slots.any { it.family == family } })
        val accepted = mutableListOf<DiagnosticTable>()
        val outcomes = plan.slots.sortedByDescending { it.required }.associate { slot ->
            require(definitions.containsKey(slot.family)) { "Unsupported family version" }
            val missing = slot.missing(plan.trace, receipts)
            if (slot.requiredEvidence.any { it.id in missing }) {
                val reason = if (slot.requiredEvidence.any { it.id in receipts && it.id in missing }) {
                    OutcomeGrade.UNCERTAIN to "unqualified-input"
                } else OutcomeGrade.UNAVAILABLE to "missing-input"
                return@associate slot.family to FamilyOutcome(slot.family, reason.first, reason.second, emptyList())
            }
            val evaluator = evaluators[slot.family]
                ?: return@associate slot.family to FamilyOutcome(slot.family, OutcomeGrade.UNAVAILABLE, "no-evaluator", emptyList())
            val eligible = (slot.requiredEvidence + slot.optionalEvidence).map { it.id }.toSet() - missing.toSet()
            val result = try {
                // A family may mutate its input buffers. Give it no reference to another family's bytes.
                val isolated = inputs.filterKeys { it in eligible }.mapValues { entry ->
                    entry.value.copy(bytes = entry.value.bytes.copyOf())
                }
                evaluator(isolated).also { checkOutcome(plan, slot, inputs, receipts, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            } catch (_: Exception) {
                FamilyOutcome(slot.family, OutcomeGrade.FAILED, "family-evaluation-failed", emptyList())
            }
            val table = result.table
            if (table != null && !withinResultBudget(accepted + table)) {
                slot.family to FamilyOutcome(slot.family, OutcomeGrade.FAILED, "result-budget-exceeded", emptyList())
            } else {
                table?.let { accepted.add(it) }
                slot.family to result
            }
        }
        return DiagnosticReport(plan, receipts, plan.slots.map { outcomes.getValue(it.family) })
    }

    fun validate(report: DiagnosticReport, inputs: Map<String, RetainedEvidence>) {
        val receipts = verifiedReceipts(report.plan, inputs)
        require(report.receipts == receipts && report.outcomes.size == report.plan.slots.size)
        for ((slot, outcome) in report.plan.slots.zip(report.outcomes)) {
            checkOutcome(report.plan, slot, inputs, receipts, outcome)
            if (slot.required) require(outcome.grade == OutcomeGrade.QUALIFIED ||
                (slot.acceptPartial && outcome.grade == OutcomeGrade.PARTIAL)) { "Required family grade not met" }
        }
    }

    private fun verifiedReceipts(plan: OperationPlan, inputs: Map<String, RetainedEvidence>): Map<String, EvidenceReceipt> {
        require(inputs.size <= 64 && inputs.values.sumOf { it.bytes.size.toLong() } <= 2_500_000L)
        val receipts = inputs.mapValues { it.value.receipt }
        plan.validateReceipts(receipts)
        inputs.values.forEach(RetainedEvidence::verify)
        return receipts
    }

    private fun checkOutcome(
        plan: OperationPlan,
        slot: FamilySlot,
        inputs: Map<String, RetainedEvidence>,
        receipts: Map<String, EvidenceReceipt>,
        outcome: FamilyOutcome
    ) {
        val definition = requireNotNull(definitions[slot.family]) { "Unsupported family version" }
        require(outcome.family == slot.family)
        val table = outcome.table
        if (table == null) {
            require(outcome.evidence.isEmpty())
            return
        }
        val missing = slot.missing(plan.trace, receipts)
        val required = slot.requiredEvidence.map { it.id }
        val declared = required + slot.optionalEvidence.map { it.id }
        require(required.all { it in outcome.evidence } && outcome.evidence.all { it in declared && it !in missing })
        if (outcome.grade == OutcomeGrade.QUALIFIED) {
            require(missing.isEmpty() && slot.optionalEvidence.all { it.id in outcome.evidence })
        }
        // Re-check existing typed table values on both the worker result and the reader path.
        definition.validate(plan, slot, inputs.filterKeys { it in outcome.evidence }, table)
    }
}
