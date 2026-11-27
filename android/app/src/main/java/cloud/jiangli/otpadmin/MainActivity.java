package cloud.jiangli.otpadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.*;
import java.net.URL;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private EditText host, key, note, accessId, accessSecret;
    private Spinner expiry;
    private TextView status, otp;
    private LinearLayout root, history;
    private Button create, refresh, copy;
    private String lastCode = "";
    private boolean busy = false;
    private final int bg = Color.rgb(16,24,39), orange=Color.rgb(255,135,53);
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String s,int size){ TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(Color.WHITE);return t; }
    private EditText field(String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(InputType.TYPE_CLASS_TEXT | (secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_NORMAL));e.setSaveEnabled(false);root.addView(e);return e;}
    private Button button(String s, LinearLayout parent){Button b=new Button(this);b.setText(s);parent.addView(b);return b;}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(42),dp(20),dp(28));root.setBackgroundColor(bg);scroll.addView(root);setContentView(scroll);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.logo);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(96),dp(96));lp.gravity=Gravity.CENTER;root.addView(logo,lp);
        TextView heading=text("JiangLi OTP Admin",24);heading.setGravity(Gravity.CENTER);heading.setTextColor(orange);root.addView(heading);
        root.addView(text("Quản trị mã truy cập",16));host=field("https://otp.ten-mien-cua-ban",false);host.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);host.setText(getPreferences(MODE_PRIVATE).getString("host",""));
        key=field("Khóa quản trị VPS",true);
        root.addView(text("Cloudflare Access (tùy chọn, nếu đã cấu hình service token)",13));accessId=field("Access Client ID",false);accessSecret=field("Access Client Secret",true);
        note=field("Ghi chú khách hàng",false);note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        root.addView(text("Hiệu lực OTP",15));expiry=new Spinner(this);expiry.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"5 phút","10 phút","30 phút","60 phút"}));expiry.setSelection(1);root.addView(expiry);
        create=button("Tạo mã OTP",root);otp=text("",32);otp.setGravity(Gravity.CENTER);otp.setTextColor(orange);otp.setTextIsSelectable(false);root.addView(otp);copy=button("Sao chép OTP",root);copy.setEnabled(false);refresh=button("Tải lịch sử",root);
        status=text("Nhập địa chỉ HTTPS và khóa quản trị.",14);root.addView(status);history=new LinearLayout(this);history.setOrientation(LinearLayout.VERTICAL);root.addView(history);
        create.setOnClickListener(v->issue());refresh.setOnClickListener(v->load());copy.setOnClickListener(v->{if(lastCode.isEmpty())return;ClipData c=ClipData.newPlainText("OTP",lastCode);if(android.os.Build.VERSION.SDK_INT>=33){android.os.PersistableBundle extras=new android.os.PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);c.getDescription().setExtras(extras);}((ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(c);status.setText("Đã sao chép mã. Chỉ gửi cho người nhận dự kiến.");});
    }
    private static class Config {String base,key,id,secret;Config(String b,String k,String i,String s){base=b;key=k;id=i;secret=s;}}
    private Config config() throws Exception {URI u=new URI(host.getText().toString().trim());if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getRawUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||!(u.getRawPath().isEmpty()||u.getRawPath().equals("/")))throw new Exception("Chỉ nhập địa chỉ gốc HTTPS, không kèm đường dẫn.");String k=key.getText().toString().trim(), i=accessId.getText().toString().trim(),s=accessSecret.getText().toString().trim();if(k.length()<32)throw new Exception("Khóa quản trị chưa hợp lệ.");if(i.isEmpty()!=s.isEmpty())throw new Exception("Cần đủ hai trường Cloudflare Access hoặc để trống cả hai.");String base="https://"+u.getRawAuthority();getPreferences(MODE_PRIVATE).edit().putString("host",base).apply();return new Config(base,k,i,s);}
    private Object api(Config c,String method,String path,JSONObject body) throws Exception {HttpsURLConnection h=(HttpsURLConnection)new URL(c.base+path).openConnection();try{h.setInstanceFollowRedirects(false);h.setConnectTimeout(12000);h.setReadTimeout(12000);h.setRequestMethod(method);h.setRequestProperty("Authorization","Bearer "+c.key);h.setRequestProperty("Accept","application/json");if(!c.id.isEmpty()){h.setRequestProperty("CF-Access-Client-Id",c.id);h.setRequestProperty("CF-Access-Client-Secret",c.secret);}if(body!=null){h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json");try(java.io.OutputStream out=h.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}}int code=h.getResponseCode();if(code<200||code>=300){throw new Exception(code==401?"Không được xác thực. Kiểm tra khóa.":code==403?"Bị từ chối. Kiểm tra Cloudflare Access.":code==429?"Quá nhiều yêu cầu. Thử lại sau.":"VPS trả lỗi HTTP "+code);}try(InputStream in=h.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>262144)throw new Exception("Phản hồi quá lớn.");out.write(buf,0,n);}return new JSONTokener(out.toString("UTF-8")).nextValue();}}finally{h.disconnect();}}
    private interface Job {Object run(Config c)throws Exception;} private interface Done {void run(Object v)throws Exception;}
    private void perform(Job job,Done done){if(busy)return;final Config c;try{c=config();}catch(Exception e){status.setText(e.getMessage());return;}busy=true;create.setEnabled(false);refresh.setEnabled(false);status.setText("Đang kết nối VPS…");worker.execute(()->{try{Object v=job.run(c);runOnUiThread(()->{if(isDestroyed())return;try{done.run(v);}catch(Exception e){status.setText("Phản hồi không hợp lệ.");}finishJob();});}catch(Exception e){runOnUiThread(()->{if(isDestroyed())return;status.setText(e instanceof java.io.IOException?"Không kết nối được VPS qua HTTPS.":e.getMessage());finishJob();});}});}
    private void finishJob(){busy=false;create.setEnabled(true);refresh.setEnabled(true);}
    private void issue(){lastCode="";otp.setText("");copy.setEnabled(false);final String label=note.getText().toString();final int minutes=new int[]{5,10,30,60}[expiry.getSelectedItemPosition()];perform(c->api(c,"POST","/api/admin/codes",new JSONObject().put("label",label).put("minutes",minutes)),v->{JSONObject r=(JSONObject)v;lastCode=r.getString("code");otp.setText(lastCode);copy.setEnabled(true);status.setText("Hết hạn: "+date(r.getLong("expires")));});}
    private String date(long sec){return java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(sec*1000));}
    private void load(){perform(c->api(c,"GET","/api/admin/codes",null),v->{history.removeAllViews();JSONArray a=(JSONArray)v;for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);String s=r.getString("status");String translated=s.equals("active")?"Chưa dùng":s.equals("used")?"Đã dùng":s.equals("revoked")?"Đã thu hồi":"Hết hạn";history.addView(text(r.optString("label","Không ghi chú")+" · "+translated+"\nHết hạn: "+date(r.getLong("expires")),15));if(s.equals("active")||s.equals("used")){String id=r.getString("id");if(id.matches("[A-Za-z0-9_-]+")){Button b=button("Thu hồi",history);b.setOnClickListener(w->new AlertDialog.Builder(this).setMessage("Thu hồi mã và phiên liên quan?").setNegativeButton("Hủy",null).setPositiveButton("Thu hồi",(d,n)->perform(c->api(c,"DELETE","/api/admin/codes/"+id,null),x->{status.setText("Đã thu hồi. Bấm tải lịch sử để cập nhật.");b.setEnabled(false);})).show());}}}status.setText("Đã tải "+a.length()+" mã.");});}
    @Override protected void onDestroy(){worker.shutdownNow();lastCode="";super.onDestroy();}
}
