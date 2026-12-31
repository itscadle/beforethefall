package world.gregs.voidps.network.login.protocol.decode

import io.ktor.utils.io.core.*
import kotlinx.io.Source
import world.gregs.voidps.network.client.Instruction
import world.gregs.voidps.network.client.instruction.InputActivity
import world.gregs.voidps.network.login.protocol.Decoder

class MovedMouseDecoder : Decoder(BYTE) {

    override suspend fun decode(packet: Source): Instruction? {
        val active = packet.remaining >= 2
        packet.skip(packet.remaining)
        return if (active) InputActivity else null
    }
}
