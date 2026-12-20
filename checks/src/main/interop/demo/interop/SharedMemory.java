package demo.interop;

import com.github.xpenatan.jparser.api.NativeBuffer;
import com.github.xpenatan.jparser.api.NativeObject;
import com.github.xpenatan.jparser.loader.JParserLibraryLoader;
import demo.shared.corelib.CoreApi;
import demo.shared.writer.WriterApi;
import demo.testlib.TestLib;

/** Two independently loaded examples. Neither example has a build dependency on the other. */
public final class SharedMemory {
    public static void main(String[] args) throws Exception {
        for (String name : args) JParserLibraryLoader.load(name);
        var test = new TestLib();
        var core = new CoreApi();
        var writer = new WriterApi();
        var text = test.createTextProbe();
        try {
            var state = core.create(0);
            try {
                if (!(text instanceof NativeObject) || !(state instanceof NativeObject))
                    throw new AssertionError("Missing shared NativeObject");
                NativeBuffer vertices = text.dataBuffer().slice(4, 4);
                if (writer.stamp(vertices) != text.data() + 4 || text.readByte(4) != 89)
                    throw new AssertionError("SharedLib failed to write TestLib memory in place");
                if (test.stamp(state.dataBuffer().slice(4, 4)) != state.data() + 4 || state.readByte(4) != 89)
                    throw new AssertionError("TestLib failed to write SharedLib memory in place");
            } finally {
                state.dispose();
            }
        } finally {
            text.dispose();
        }
        for (String type : new String[]{"NativeObject", "NativeBuffer", "helper/NativeFloatArray"}) {
            var resources = SharedMemory.class.getClassLoader().getResources("com/github/xpenatan/jparser/api/" + type + ".class");
            if (java.util.Collections.list(resources).size() != 1) throw new AssertionError("Duplicated or missing " + type);
        }
        System.out.println("TestLib and SharedLib direct native buffer exchange pass");
    }
}
