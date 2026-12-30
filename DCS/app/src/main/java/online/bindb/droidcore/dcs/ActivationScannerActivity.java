package online.bindb.droidcore.dcs;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Camera-only QR reader. Frames are processed locally and never stored or transmitted. */
@SuppressWarnings("deprecation")
public final class ActivationScannerActivity extends Activity implements SurfaceHolder.Callback {
    static final String PREFIX="prefix",RESULT="code";
    private static final int CAMERA_REQUEST=438;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Camera camera;
    private SurfaceHolder holder;
    private TextView status;
    private boolean resumed, surfaceReady, askingPermission, permissionDenied, finished;
    private String prefix;
    private int generation;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);prefix=getIntent().getStringExtra(PREFIX);if(prefix==null){finish();return;}
        
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout shell=new LinearLayout(this);shell.setOrientation(LinearLayout.VERTICAL);shell.setBackgroundColor(Color.BLACK);
        shell.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        TextView title=new TextView(this);title.setText(getTitle());title.setTextColor(Color.WHITE);title.setTextSize(24);title.setGravity(Gravity.CENTER);title.setPadding(0,dp(16),0,dp(16));shell.addView(title);
        SurfaceView preview=new SurfaceView(this);holder=preview.getHolder();holder.addCallback(this);shell.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        status=new TextView(this);status.setText(R.string.scan_hint);status.setTextColor(Color.WHITE);status.setTextSize(16);status.setGravity(Gravity.CENTER);status.setPadding(dp(24),dp(16),dp(24),dp(16));status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);shell.addView(status);
        Button cancel=new Button(this);cancel.setText(R.string.scan_manual);cancel.setAllCaps(false);cancel.setOnClickListener(v->finish());cancel.setMinHeight(dp(48));shell.addView(cancel);setContentView(shell);shell.requestApplyInsets();
    }
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    @Override protected void onResume(){super.onResume();resumed=true;maybeOpen();}
    @Override protected void onPause(){resumed=false;closeCamera();super.onPause();}
    @Override protected void onDestroy(){closeCamera();worker.shutdownNow();super.onDestroy();}
    @Override public void surfaceCreated(SurfaceHolder h){surfaceReady=true;maybeOpen();}
    @Override public void surfaceChanged(SurfaceHolder h,int format,int width,int height){surfaceReady=true;maybeOpen();}
    @Override public void surfaceDestroyed(SurfaceHolder h){surfaceReady=false;closeCamera();}
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results){
        super.onRequestPermissionsResult(request,perms,results);
        if(request!=CAMERA_REQUEST)return;askingPermission=false;
        if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)maybeOpen();
        else {permissionDenied=true;status.setText(R.string.scan_denied);}
    }
    private void maybeOpen(){
        if(!resumed||!surfaceReady||camera!=null||finished)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            if(!askingPermission&&!permissionDenied){askingPermission=true;requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);}return;
        }
        try{
            int id=-1;Camera.CameraInfo info=new Camera.CameraInfo();
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){id=i;break;}}
            if(id<0)throw new IllegalStateException("No back camera");
            camera=Camera.open(id);
            Camera.Parameters params=camera.getParameters();
            Camera.Size chosen=null;
            for(Camera.Size s:params.getSupportedPreviewSizes()){
                if(s.width>1600||s.height>1200)continue;
                if(chosen==null||Math.abs(s.width-1280)+Math.abs(s.height-720)<Math.abs(chosen.width-1280)+Math.abs(chosen.height-720))chosen=s;
            }
            if(chosen!=null)params.setPreviewSize(chosen.width,chosen.height);
            params.setPreviewFormat(ImageFormat.NV21);
            if(params.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(params);camera.setDisplayOrientation((info.orientation-getDisplayDegrees()+360)%360);
            camera.setPreviewDisplay(holder);camera.startPreview();
            status.setText(R.string.scan_hint);
            nextFrame(camera,generation);
        }catch(Exception e){closeCamera();status.setText(R.string.scan_unavailable);}
    }
    /** Large screens may ignore the portrait request. */
    private int getDisplayDegrees(){return getWindowManager().getDefaultDisplay().getRotation()*90;}
    private void nextFrame(Camera source,int gen){
        if(!resumed||finished||camera!=source||generation!=gen)return;
        try{source.setOneShotPreviewCallback((bytes,c)->{
            if(bytes==null||camera!=c||generation!=gen)return;
            Camera.Size size=c.getParameters().getPreviewSize();
            byte[] frame=bytes.clone();int width=size.width,height=size.height;
            worker.execute(()->{
                String scanned=null;
                try{
                    PlanarYUVLuminanceSource luminance=new PlanarYUVLuminanceSource(frame,width,height,0,0,width,height,false);
                    Result result=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(luminance)));
                    scanned=result.getText();
                }catch(Exception ignored){}
                final String value=scanned;
                main.post(()->{
                    if(!resumed||finished||camera!=c||generation!=gen)return;
                    if(value!=null&&value.matches(java.util.regex.Pattern.quote(prefix)+"[A-Za-z0-9_-]{43}")){
                        finished=true;closeCamera();setResult(RESULT_OK,new Intent().putExtra(RESULT,value));finish();
                    }else{
                        if(value!=null)status.setText(R.string.scan_wrong);
                        main.postDelayed(()->nextFrame(c,gen),160);
                    }
                });
            });
        });}catch(RuntimeException e){closeCamera();status.setText(R.string.scan_unavailable);}
    }
    private void closeCamera(){generation++;main.removeCallbacksAndMessages(null);Camera old=camera;camera=null;if(old!=null){try{old.setPreviewCallback(null);old.stopPreview();}catch(RuntimeException ignored){}try{old.release();}catch(RuntimeException ignored){}}}
}
