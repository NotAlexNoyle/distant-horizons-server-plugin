/*
 * DH Support, server-side support for Distant Horizons.
 * Copyright (C) 2024 Jim C K Flaten
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package no.jckf.dhsupport.core.bytestream;

import junit.framework.TestCase;

public class VarIntTest extends TestCase
{
    public void testVarIntsSurviveEncoding()
    {
        int[] values = { 0, 1, 127, 128, 255, 16383, 16384, Integer.MAX_VALUE };

        Encoder encoder = new Encoder();

        for (int value : values) {
            encoder.writeVarInt(value);
        }

        Decoder decoder = new Decoder(encoder.toByteArray());

        for (int value : values) {
            assertEquals(value, decoder.readVarInt());
        }
    }

    public void testZigZagVarIntsSurviveEncoding()
    {
        // Zigzag values use one more bit than plain ones, so the range is half that of an int.
        int[] values = { 0, -1, 1, -64, 64, -4096, 4095, -(1 << 30), (1 << 30) - 1 };

        Encoder encoder = new Encoder();

        for (int value : values) {
            encoder.writeZigZagVarInt(value);
        }

        Decoder decoder = new Decoder(encoder.toByteArray());

        for (int value : values) {
            assertEquals(value, decoder.readZigZagVarInt());
        }
    }

    public void testVarIntLength()
    {
        Encoder encoder = new Encoder();
        encoder.writeVarInt(127);
        encoder.writeVarInt(128);

        assertEquals(3, encoder.toByteArray().length);
    }

    public void testNegativeVarIntIsRejected()
    {
        try {
            new Encoder().writeVarInt(-1);
            fail();
        } catch (IllegalArgumentException exception) {
            // Expected.
        }
    }
}
