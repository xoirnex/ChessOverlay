package org.example.chessoverlay;
import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    private LinearLayout body;
    private SharedPreferences prefs;
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView label(String value,int sp){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setPadding(0,dp(8),0,dp(4));body.addView(t);return t;
    }
    private Button button(String text,Runnable action){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);body.addView(b);b.setOnClickListener(v->action.run());return b;
    }
    private void slider(String name,String key,int min,int max,int def,String unit){
        int value=prefs.getInt(key,def);
        TextView t=label(name+" · "+value+unit,15);
        SeekBar bar=new SeekBar(this);bar.setMin(min);bar.setMax(max);bar.setProgress(value);body.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int v,boolean user){if(user){prefs.edit().putInt(key,v).apply();t.setText(name+" · "+v+unit);}}
            public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
        });
    }
    private void color(String name,String key,int def){
        Button b=button(name,()->{EditText e=new EditText(this);e.setSingleLine();e.setText(String.format("#%06X",prefs.getInt(key,def)&0xffffff));
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(name+" · #RRGGBB").setView(e)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();dialog.show();
            dialog.getButton(-1).setOnClickListener(v->{String hex=e.getText().toString().trim();
                if(!hex.matches("#[0-9a-fA-F]{6}")){e.setError("Например #00E676");return;}
                int c=Color.parseColor(hex);prefs.edit().putInt(key,c).apply();dialog.dismiss();recreate();});
        });b.setTextColor(prefs.getInt(key,def));
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);prefs=getSharedPreferences("settings",MODE_PRIVATE);
        ScrollView scroll=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(1);
        body.setPadding(dp(20),dp(32),dp(20),dp(40));scroll.addView(body);setContentView(scroll);
        label("ChessOverlay",30);label("Тренировки против ботов",17);
        button("Разрешить оверлей",()->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
        button("Запустить анализ",()->{
            if(!Settings.canDrawOverlays(this)){Toast.makeText(this,"Сначала разрешите оверлей",0).show();return;}
            startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),101);
        });
        button("Остановить анализ",()->stopService(new Intent(this,OverlayService.class)));
        label("Выберите весь экран и откройте доску. «Найти доску» запускает поиск и повторную синхронизацию. Нижний цвет можно переключить. Кнопка очереди хода при удержании открывает FEN.",15);
        label("Расчёт",22);slider("Варианты","count",1,3,3,"");slider("Время","time",50,600,200," мс");slider("Предельная глубина","depth",4,24,15,"");
        label("Стрелки",22);slider("Прозрачность (100% — непрозрачная)","alpha",10,80,65,"%");slider("Толщина линии","width",3,12,9,"% клетки");
        color("Лучший ход","best",0xff00e676);color("Потеря до 0,35 пешки","near",0xff00b0ff);color("Потеря до 1,20 пешки","ok",0xffffd600);
        label("Диагностика",22);label(prefs.getString("error","Ошибок запуска не записано."),14);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==101&&result==RESULT_OK&&data!=null){
            startForegroundService(new Intent(this,OverlayService.class).putExtra("result",result).putExtra("data",data));moveTaskToBack(true);
        }
    }
}
