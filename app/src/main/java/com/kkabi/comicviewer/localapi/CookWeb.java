package com.kkabi.comicviewer.localapi;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;

final class CookWeb {
    static void addRow(Context c,LinearLayout list){
        Button b=new Button(c);
        b.setText("쿡마나 회차 웹으로 열기");
        b.setAllCaps(false);
        list.addView(b);
        b.setOnClickListener(v->prompt(c));
    }
    private static void prompt(Context c){
        EditText field=new EditText(c);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        field.setContentDescription("쿡마나 회차 링크");
        field.setHint(ApiSettings.cookOrigin()+"/detail/회차번호");
        AlertDialog picker=new AlertDialog.Builder(c)
            .setTitle("쿡마나 회차 웹으로 열기")
            .setMessage("회차 링크 전체를 붙여넣으세요. 주소를 변경했다면 저장한 쿡마나 주소로 열립니다.")
            .setView(field).setNegativeButton("취소",null).setPositiveButton("열기",null).create();
        picker.setOnShowListener(l->picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String entry=CookLink.episode(field.getText().toString(),ApiSettings.cookOrigin());
            if(entry==null){field.setError("쿡마나 또는 설정한 쿡마나 도메인의 HTTPS 회차 링크를 입력하세요.");return;}
            picker.dismiss();
            open(c,entry);
        }));
        picker.show();
    }
    static void open(Context c,String entry){
        try{CookViewer.open(c,entry);}
        catch(RuntimeException e){new AlertDialog.Builder(c).setTitle("쿡마나 웹 보기를 시작하지 못했습니다")
            .setMessage("일반 브라우저에서 같은 회차를 열 수 있습니다.")
            .setPositiveButton("브라우저에서 열기",(d,w)->CookViewer.browser(c,entry))
            .setNegativeButton("닫기",null).show();}
    }
}
