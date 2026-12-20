package demo.game;

import demo.game.scenarios.ArrayCalls;
import demo.game.scenarios.CallbackCalls;
import demo.game.scenarios.EnumCalls;
import demo.game.scenarios.FieldCalls;
import demo.game.scenarios.MemberCalls;
import demo.game.scenarios.NamedCallbacks;
import demo.game.scenarios.OperatorCalls;
import demo.game.scenarios.InheritanceCalls;
import demo.game.scenarios.ObjectCalls;
import demo.game.scenarios.RawArrayCalls;
import demo.game.scenarios.RuntimeCalls;
import demo.game.scenarios.ScalarCalls;
import demo.game.scenarios.TransferCalls;
import demo.game.scenarios.TypedCallbacks;
import demo.testlib.TestLib;

public final class Game {
    public static void verify(TestLib api) {
        RuntimeCalls.verify(api);
        ScalarCalls.verify(api);
        TransferCalls.verify(api);
        ArrayCalls.verify(api);
        RawArrayCalls.verify(api);
        FieldCalls.verify(api);
        ObjectCalls.verify(api);
        MemberCalls.verify(api);
        OperatorCalls.verify(api);
        InheritanceCalls.verify(api);
        EnumCalls.verify(api);
        CallbackCalls.verify(api);
        TypedCallbacks.verify(api);
        NamedCallbacks.verify(api);
        HandleContracts.verifyClosedHandle(api);
        HandleContracts.verifyOverflow(api);
    }

    private Game() {}
}
