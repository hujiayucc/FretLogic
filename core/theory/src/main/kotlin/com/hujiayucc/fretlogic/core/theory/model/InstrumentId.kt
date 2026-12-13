package com.hujiayucc.fretlogic.core.theory.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Stable v1 wire names. The audio module owns synthesis parameters and sample banks. */
@Serializable
enum class InstrumentId {
    ACOUSTIC_STEEL, NYLON_CLASSICAL, ELECTRIC_CLEAN, ELECTRIC_OVERDRIVE, FINGERSTYLE_BASS
}

/** A selection is a set in display order. Empty means consult the live default at each attack. */
fun Collection<InstrumentId>.orderedInstruments(): List<InstrumentId> =
    if (isEmpty()) emptyList() else InstrumentId.entries.filter { it in this }

internal object InstrumentListSerializer : KSerializer<List<InstrumentId>> {
    private val delegate = ListSerializer(InstrumentId.serializer())
    override val descriptor = delegate.descriptor
    override fun serialize(encoder: Encoder, value: List<InstrumentId>) =
        delegate.serialize(encoder, value.orderedInstruments())

    override fun deserialize(decoder: Decoder) = delegate.deserialize(decoder).orderedInstruments()
}
