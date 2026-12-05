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

package no.jckf.dhsupport.core.dataobject;

import junit.framework.TestCase;
import no.jckf.dhsupport.core.bytestream.Encoder;
import org.tukaani.xz.XZInputStream;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Decodes LODs the way a Distant Horizons client does, to check that what comes out is what went in.
 *
 * @see FullDataSourceV2DTO#readBlobToDataSourceDataArrayV2
 */
public class LodEncodingTest extends TestCase
{
    protected static final int WORLD_HEIGHT = 384;

    public void testColumnsSurviveEncoding() throws IOException
    {
        List<List<DataPoint>> columns = randomColumns(new Random(1234));

        DataInputStream in = new DataInputStream(new ByteArrayInputStream(encode(columns)));

        in.readLong(); // Position
        in.readInt(); // Checksum

        long[][] decoded = new long[Lod.width * Lod.width][];

        readColumns(readBlob(in), decoded, 1, Lod.width - 1, 1, Lod.width - 1);
        readColumns(readBlob(in), decoded, 0, Lod.width, 0, 1); // North
        readColumns(readBlob(in), decoded, 0, Lod.width, Lod.width - 1, Lod.width); // South
        readColumns(readBlob(in), decoded, Lod.width - 1, Lod.width, 0, Lod.width); // East
        readColumns(readBlob(in), decoded, 0, 1, 0, Lod.width); // West

        for (int i = 0; i < decoded.length; i++) {
            List<DataPoint> column = columns.get(i);

            assertNotNull("Column " + i + " was not sent", decoded[i]);
            assertEquals("Length of column " + i, column.size(), decoded[i].length);

            for (int j = 0; j < decoded[i].length; j++) {
                assertEquals("Data point " + j + " of column " + i, column.get(j).data, decoded[i][j]);
            }
        }

        // Generation steps and world compression types, one byte per column.
        readBlob(in).readFully(new byte[Lod.width * Lod.width]);
        readBlob(in).readFully(new byte[Lod.width * Lod.width]);

        // Mappings.
        assertEquals(0, readBlob(in).readInt());

        // Clients treat anything below 3 as outdated, and will keep asking for it again.
        assertEquals(3, in.readByte());
    }

    public void testEmptyColumnsSurviveEncoding() throws IOException
    {
        List<List<DataPoint>> columns = new ArrayList<>();

        for (int i = 0; i < Lod.width * Lod.width; i++) {
            columns.add(new ArrayList<>());
        }

        DataInputStream in = new DataInputStream(new ByteArrayInputStream(encode(columns)));

        in.readLong();
        in.readInt();

        long[][] decoded = new long[Lod.width * Lod.width][];

        readColumns(readBlob(in), decoded, 1, Lod.width - 1, 1, Lod.width - 1);

        assertEquals(0, decoded[Lod.width + 1].length);
    }

    protected static byte[] encode(List<List<DataPoint>> columns)
    {
        SectionPosition position = new SectionPosition();
        position.setDetailLevel(6);
        position.setX(-3);
        position.setZ(7);

        Encoder encoder = new Encoder();

        new Lod(null, position, new ArrayList<>(), columns, new ArrayList<>()).encode(encoder);

        return encoder.toByteArray();
    }

    /** Columns of touching data points from the top down, with the occasional gap, dark data point and empty column. */
    protected static List<List<DataPoint>> randomColumns(Random random)
    {
        List<List<DataPoint>> columns = new ArrayList<>();

        for (int i = 0; i < Lod.width * Lod.width; i++) {
            List<DataPoint> column = new ArrayList<>();

            int top = random.nextInt(10) == 0 ? 0 : WORLD_HEIGHT;

            while (top > 0) {
                int height = Math.min(top, 1 + random.nextInt(200));

                DataPoint dataPoint = new DataPoint();
                dataPoint.setMappingId(random.nextInt(300));
                dataPoint.setHeight(height);
                dataPoint.setStartY(top - height);

                if (random.nextInt(4) != 0) {
                    dataPoint.setSkyLight((byte) random.nextInt(16));
                    dataPoint.setBlockLight((byte) random.nextInt(16));
                }

                column.add(dataPoint);

                top -= height;

                if (random.nextInt(5) == 0) {
                    top -= random.nextInt(3);
                }
            }

            columns.add(column);
        }

        return columns;
    }

    /** The plugin flushes its compressed streams without finishing them, so these can not be read to the end. */
    protected static DataInputStream readBlob(DataInputStream in) throws IOException
    {
        byte[] compressed = new byte[in.readInt()];
        in.readFully(compressed);

        return new DataInputStream(new XZInputStream(new ByteArrayInputStream(compressed)));
    }

    protected static void readColumns(DataInputStream in, long[][] columns, int minX, int maxX, int minZ, int maxZ) throws IOException
    {
        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                columns[x * Lod.width + z] = new long[readVarInt(in)];
            }
        }

        // Mapping ID in the low bits, with "is discontinuous" as start Y and "has light" as block light for now.
        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                long[] column = columns[x * Lod.width + z];

                for (int i = 0; i < column.length; i++) {
                    int encodedId = readVarInt(in);

                    DataPoint dataPoint = new DataPoint();
                    dataPoint.setMappingId(encodedId >> 2);
                    dataPoint.setStartY(encodedId & 1);
                    dataPoint.setBlockLight((byte) (encodedId & 2));

                    column[i] = dataPoint.data;
                }
            }
        }

        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                long[] column = columns[x * Lod.width + z];

                for (int i = 0; i < column.length; i++) {
                    DataPoint dataPoint = wrap(column[i]);
                    dataPoint.setHeight(readVarInt(in));

                    column[i] = dataPoint.data;
                }
            }
        }

        int previousStartY = 0;

        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                long[] column = columns[x * Lod.width + z];

                for (int i = 0; i < column.length; i++) {
                    DataPoint dataPoint = wrap(column[i]);

                    int error = 0;

                    if (dataPoint.getStartY() != 0) {
                        int zigZag = readVarInt(in);
                        error = (zigZag >>> 1) ^ -(zigZag & 1);
                    }

                    int startY = previousStartY - dataPoint.getHeight() + error;
                    dataPoint.setStartY(startY);
                    previousStartY = startY;

                    column[i] = dataPoint.data;
                }
            }
        }

        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                long[] column = columns[x * Lod.width + z];

                for (int i = 0; i < column.length; i++) {
                    DataPoint dataPoint = wrap(column[i]);

                    byte packedLight = dataPoint.getBlockLight() != 0 ? in.readByte() : 0;

                    dataPoint.setSkyLight((byte) (packedLight & 0xF));
                    dataPoint.setBlockLight((byte) ((packedLight >> 4) & 0xF));

                    column[i] = dataPoint.data;
                }
            }
        }
    }

    protected static DataPoint wrap(long data)
    {
        DataPoint dataPoint = new DataPoint();
        dataPoint.data = data;

        return dataPoint;
    }

    protected static int readVarInt(DataInputStream in) throws IOException
    {
        int value = 0;
        int shift = 0;
        byte b;

        do {
            assertTrue("Varint is too long", shift < 32);

            b = in.readByte();
            value |= (b & 127) << shift;
            shift += 7;
        } while ((b & 128) != 0);

        return value;
    }
}
