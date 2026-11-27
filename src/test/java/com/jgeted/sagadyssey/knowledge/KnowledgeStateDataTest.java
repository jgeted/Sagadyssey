package com.jgeted.sagadyssey.knowledge;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class KnowledgeStateDataTest {
    @Test
    void repeatedSameSourceReconfirmsWithoutConfidenceInflation() {
        KnowledgeStateData data = new KnowledgeStateData();
        UUID knower = UUID.randomUUID();
        FactKey key = new FactKey(UUID.randomUUID(), "need.food", "grain");
        data.observe(knower, key, "似乎缺粮", PrecisionBand.IMPRESSION, 0.6D,
                "观察", 10L, 100L, DisclosurePolicy.SHAREABLE);
        BeliefRecord updated = data.observe(knower, key, "似乎缺粮", PrecisionBand.IMPRESSION,
                0.6D, "观察", 20L, 100L, DisclosurePolicy.SHAREABLE);

        assertEquals(1, data.beliefsAbout(knower, key.subjectId()).size());
        assertEquals(0.6D, updated.confidence(), 0.0001D);
        assertEquals(20L, updated.lastConfirmedAt());
        assertFalse(updated.staleAt(120L));
        assertTrue(updated.staleAt(121L));
    }

    @Test
    void independentConflictingSourcesRemainSeparate() {
        KnowledgeStateData data = new KnowledgeStateData();
        UUID knower = UUID.randomUUID();
        FactKey key = new FactKey(UUID.randomUUID(), "household.name", "");
        data.testimony(knower, UUID.randomUUID(), key, "河岸家", PrecisionBand.CATEGORY,
                0.5D, 10L, 1_000L, DisclosurePolicy.SHAREABLE);
        data.document(knower, UUID.randomUUID(), key, "石桥家", PrecisionBand.EXACT,
                0.9D, 11L, 10_000L, DisclosurePolicy.PUBLIC);

        var beliefs = data.beliefsAbout(knower, key.subjectId());
        assertEquals(2, beliefs.size());
        assertEquals(2, beliefs.stream().map(BeliefRecord::displayValue).distinct().count());
    }

    @Test
    void beliefNbtRoundTripPreservesProvenanceAndDisclosure() {
        KnowledgeStateData data = new KnowledgeStateData();
        UUID knower = UUID.randomUUID();
        UUID speaker = UUID.randomUUID();
        FactKey key = new FactKey(UUID.randomUUID(), "identity.profession", "");
        BeliefRecord original = data.selfReport(knower, speaker, key, "铁匠学徒",
                PrecisionBand.CATEGORY, 0.8D, 30L, 200L, DisclosurePolicy.PRIVATE);

        BeliefRecord loaded = BeliefRecord.load(original.save());

        assertEquals(original, loaded);
        assertEquals(java.util.List.of(speaker), loaded.provenanceChain());
    }

    @Test
    void retellingCirclesKeepOneSourceAndCorrectionsReachOnlyTheirRecipients() {
        KnowledgeStateData data = new KnowledgeStateData();
        UUID witness = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        FactKey key = new FactKey(UUID.randomUUID(), "housing_work_opportunity", "v7");
        BeliefRecord original = data.observe(witness, key, "There was a posting", PrecisionBand.CATEGORY,
                0.9, "firsthand", 10, 200, DisclosurePolicy.SHAREABLE);
        assertTrue(data.relay(original, first, 11));
        BeliefRecord heard = data.beliefsAbout(first, key.subjectId()).getFirst();
        assertTrue(data.relay(heard, second, 12));
        BeliefRecord heardAgain = data.beliefsAbout(second, key.subjectId()).getFirst();
        assertFalse(data.relay(heardAgain, first, 13));
        assertFalse(data.relay(heardAgain, witness, 14));
        assertEquals(1, data.beliefsAbout(first, key.subjectId()).size());
        assertEquals(KnowledgeSourceKind.TESTIMONY, heardAgain.source());
        assertEquals(original.id(), heardAgain.provenanceChain().getFirst());
        assertEquals(original.staleAfter(), heardAgain.staleAfter());

        BeliefRecord correction = data.correct(witness, original.id(), original.revision(),
                "Posting withdrawn", PrecisionBand.CATEGORY, 0.3, 15, 100);
        assertNotNull(correction);
        assertTrue(data.relay(correction, first, 16));
        assertEquals("There was a posting", data.beliefsAbout(second, key.subjectId()).getFirst().displayValue());
        assertEquals(0.3, data.beliefsAbout(first, key.subjectId()).getFirst().confidence());
        assertEquals(java.util.List.of(heard), data.superseded(heard.id()));

        var loaded = KnowledgeStateData.FACTORY.deserializer().apply(data.save(new net.minecraft.nbt.CompoundTag(), null), null);
        var correctedRetelling = loaded.beliefsAbout(first, key.subjectId()).getFirst();
        assertTrue(loaded.isCorrection(correctedRetelling.id()));
        assertTrue(loaded.relay(correctedRetelling, second, 17));
        assertEquals("Posting withdrawn", loaded.beliefsAbout(second, key.subjectId()).getFirst().displayValue());
        assertFalse(loaded.relay(correctedRetelling, witness, 18));
    }
}
