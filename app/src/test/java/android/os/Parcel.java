package android.os;

import java.util.ArrayList;
import java.util.List;

/**
 * Nur für lokale JVM-Unit-Tests (Issue #20): funktionsfähiger Ersatz für
 * android.os.Parcel.
 *
 * Der "mockable android.jar" liefert für Unit-Tests nur Stubs – jede
 * Methode wirft RuntimeException("... not mocked"). writeToParcel() und
 * readFromParcel() lassen sich damit auf der JVM nicht testen. Diese
 * Klasse liegt im Test-Source-Set und verdrängt den Stub über den
 * Test-Classpath (Test-Klassen liegen vor dem android.jar), damit
 * Parcelable-Roundtrips in testDebugUnitTest tatsächlich ausgeführt
 * werden. Auf dem Gerät/instrumentierten Tests ist sie wirkungslos,
 * weil dort das echte Framework-Parcel verwendet wird.
 *
 * Implementiert bewusst nur die von der App genutzten Methoden mit den
 * exakten JVM-Signaturen des echten android.os.Parcel, damit der gegen
 * das echte android.jar kompilierte Produktionscode binärkompatibel
 * bleibt. Schreiben und Lesen sind symmetrisch; das Wire-Format weicht
 * vom echten Android-Parcel ab – für die Tests zählt allein die
 * Schreib-/Lesesymmetrie, nicht das Binärformat.
 */
public class Parcel {
    private final List<Object> buffer = new ArrayList<>();
    private int position = 0;

    public static Parcel obtain() {
        return new Parcel();
    }

    public void recycle() {
        // Der Puffer wird vom GC eingesammelt; nichts zu tun.
    }

    public void setDataPosition(int pos) {
        position = pos;
    }

    public int dataSize() {
        return buffer.size();
    }

    public void writeInt(int value) {
        buffer.add(value);
    }

    public int readInt() {
        return (Integer) buffer.get(position++);
    }

    public void writeLong(long value) {
        buffer.add(value);
    }

    public long readLong() {
        return (Long) buffer.get(position++);
    }

    public void writeString(String value) {
        buffer.add(value);
    }

    public String readString() {
        return (String) buffer.get(position++);
    }

    public <T extends Parcelable> void writeTypedList(List<T> value) {
        writeInt(value.size());
        for (T item : value) {
            writeTypedObject(item, 0);
        }
    }

    public <T> void readTypedList(List<T> list, Parcelable.Creator<T> c) {
        int n = readInt();
        list.clear();
        for (int i = 0; i < n; i++) {
            list.add(readTypedObject(c));
        }
    }

    public <T extends Parcelable> void writeTypedObject(T value, int flags) {
        if (value == null) {
            writeInt(0);
            return;
        }
        writeInt(1);
        value.writeToParcel(this, flags);
    }

    public <T> T readTypedObject(Parcelable.Creator<T> c) {
        return readInt() != 0 ? c.createFromParcel(this) : null;
    }
}
