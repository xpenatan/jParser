package demo.game.scenarios;

import demo.testlib.NativeFloat3;
import demo.testlib.NativeFloatArray;
import demo.testlib.NativeInt;
import demo.testlib.NativeString;
import demo.testlib.TestLib;

public final class RuntimeCalls {
    public static void verify(TestLib api) {
        int live = api.liveTextProbes();
        try (var text = api.createTextProbe()) {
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
            text.native_releaseOwnership();
            if (text.native_hasOwnership()) throw new IllegalStateException("Ownership release");
            text.native_takeOwnership();
            try (var alias = api.createTextProbe()) {
                alias.close();
                alias.native_copy(text);
                if (alias.native_hasOwnership() || !"second".equals(alias.retained()))
                    throw new IllegalStateException("Borrowed alias");
                try {
                    alias.native_takeOwnership();
                    throw new IllegalArgumentException("Alias claimed ownership");
                } catch (IllegalStateException expected) {
                    alias.native_reset();
                }
                if (alias.jParserAlive()) throw new IllegalStateException("Alias reset");
                alias.native_copy(text);
                text.dispose();
                if (alias.jParserAlive()) throw new IllegalStateException("Expired alias");
            }
        }
        if (api.liveTextProbes() != live) throw new IllegalStateException("Native object leak");
        try (var count = new NativeInt(0);
             var point = new NativeFloat3(1, 2, 3);
             var array = new NativeFloatArray(0);
             var name = new NativeString("mesh")) {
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
