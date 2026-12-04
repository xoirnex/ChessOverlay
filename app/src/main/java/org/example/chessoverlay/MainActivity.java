package org.example.chessoverlay;
import android.app.*;
import android.content.*;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(32,40,32,32);
        TextView t=new TextView(this);t.setText("Chess Overlay Lab 0.3\n\nТолько для тренировок против компьютерных ботов.\n\n1. Разрешите отображение поверх окон.\n2. Запустите захват всего экрана.\n3. При первом запуске откройте начальную позицию и нажмите «Найти доску». Затем можно повторно искать доску в середине тренировки с той же темой фигур.\n\nДоска и цвет нижней стороны определяются автоматически. При ошибке нажмите «Белые ↓» / «Чёрные ↓». Если очередь хода не определена, выберите её кнопкой «Чей ход?». Стрелки показываются только для нижней стороны. При восстановлении по изображению рокировка и взятие на проходе не предполагаются.");t.setTextSize(17);l.addView(t);
        Button p=new Button(this);p.setText("Разрешить отображение поверх окон");l.addView(p);
        p.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
        Button start=new Button(this);start.setText("Запустить захват экрана");l.addView(start);
        start.setOnClickListener(v->{
            if(!Settings.canDrawOverlays(this)){Toast.makeText(this,"Сначала разрешите оверлей",0).show();return;}
            if(!new java.io.File(getApplicationInfo().nativeLibraryDir,"libstockfish.so").canExecute()){Toast.makeText(this,"Stockfish не установлен в APK",1).show();return;}
            startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),101);
        });
        Button stop=new Button(this);stop.setText("Остановить");l.addView(stop);stop.setOnClickListener(v->stopService(new Intent(this,OverlayService.class)));
        setContentView(l);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==101&&result==RESULT_OK&&data!=null){
            Intent s=new Intent(this,OverlayService.class).putExtra("result",result).putExtra("data",data);
            startForegroundService(s);moveTaskToBack(true);
        }
    }
}