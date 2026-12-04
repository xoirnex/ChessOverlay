package org.example.chessoverlay;
import android.app.*;
import android.os.Bundle;
public final class BoardRunner extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{BoardChecks.run(getTargetContext());result.putString("result","BOARD_CHECKS_PASS");finish(Activity.RESULT_OK,result);}
        catch(Throwable e){result.putString("result",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}
    }
}
