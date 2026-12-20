package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.TestLib;

public final class RuntimeCalls {
    public static void verify(TestLib api) {
        int live = api.liveTextProbes();
        var text = api.createTextProbe();
        try {
            if (!"hello".equals(text.echoText("hello"))) throw new IllegalStateException("String binding");
            for (char unit : new char[]{0, 0x7fff, 0x8000, 0xffff}) {
                if (text.codeUnit(unit) != unit) throw new IllegalStateException("UTF-16 binding");
            }
            text.retain("first");
            if (!"first".equals(text.retained())) throw new IllegalStateException("Retained string");
            text.retain("second");
            if (!"second".equals(text.retained())) throw new IllegalStateException("Replaced string");
            text.retain(null);
            if (!"".equals(text.retained())) throw new IllegalStateException("Null string");
            text.retain("second");
            var view = text.dataBuffer().slice(4, 4);
            if (api.stamp(view) != text.data() + 4 || text.readByte(4) != 89)
                throw new IllegalStateException("Native storage was copied");
            text.resizeBytes(64);
            try {
                api.stamp(view);
                throw new RuntimeException("View survived resize");
            } catch (JParserException expected) {
                // Resizing can move the storage.
            }
            text.native_releaseOwnership();
            if (text.native_hasOwnership()) throw new IllegalStateException("Ownership release");
            text.native_takeOwnership();
            var alias = api.createTextProbe();
            try {
                alias.close();
                alias.native_copy(text);
                if (alias.native_hasOwnership() || !"second".equals(alias.retained()))
                    throw new IllegalStateException("Borrowed alias");
                var borrowed = alias.dataBuffer();
                text.resizeBytes(128);
                try {
                    borrowed.byteSize();
                    throw new RuntimeException("Alias survived owner resize");
                } catch (JParserException expected) {}
                var reset = alias.dataBuffer();
                try {
                    alias.native_takeOwnership();
                    throw new IllegalArgumentException("Alias claimed ownership");
                } catch (JParserException expected) {
                    alias.native_reset();
                }
                try {
                    reset.byteSize();
                    throw new RuntimeException("View survived manual reset");
                } catch (JParserException expected) {}
                if (alias.jParserAlive()) throw new IllegalStateException("Alias reset");
                alias.native_copy(text);
                var ownerView = alias.dataBuffer();
                text.dispose();
                try {
                    ownerView.byteSize();
                    throw new RuntimeException("Alias view survived owner disposal");
                } catch (JParserException expected) {}
                if (alias.jParserAlive()) throw new IllegalStateException("Expired alias");
            } finally {
                alias.dispose();
            }
        } finally {
            text.dispose();
        }
        if (api.liveTextProbes() != live) throw new IllegalStateException("Native object leak");
        try (var count = api.memory().intValue(0);
             var point = api.memory().float3(1, 2, 3);
             var array = api.memory().floats(0);
             var name = api.memory().string("mesh")) {
            if (array.bytes().byteSize() != 0) throw new IllegalStateException("Empty buffer");
            array.copyTo(new float[0], 0, 0, 0);
            array.resize(3);
            name.set("mésĥ");
            if (!"mésĥ".equals(name.value())) throw new IllegalStateException("UTF-8 storage");
            name.set("mesh");
            array.copyFrom(new float[]{point.x(), point.y(), point.z()}, 0, 0, 3);
            count.set(array.size());
            float[] values = new float[3];
            array.copyTo(values, 0, 0, 3);
            if (count.get() != 3 || values[0] != 1 || values[1] != 2 || values[2] != 3 || !"mesh".equals(name.value()))
                throw new IllegalStateException("Native storage");
        }
    }

    private RuntimeCalls() {}
}
