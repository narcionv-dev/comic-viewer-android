package com.kkabi.comicviewer.localapi;

final class SafeReport {
 static final int NONE=0, CONNECT=1, HTTP=2, SSL=3, REDIRECT=4, API_CONNECT=5, API_HTTP=6, API_SSL=7, NO_IMAGE=8, PROBE=9, IMAGE_ERROR=10;
 static boolean problem(int kind, int count, int bad, boolean waited, boolean visible){
  return kind!=NONE || (visible && waited && count==0) || (visible && bad>0);
 }
 static String report(String domain,int code,int api,int total,int good,int bad,int stage,boolean js,boolean dom,boolean keyFile){
  String host;
  try {host=java.net.URI.create(Origin.normalize(domain)).getHost();} catch(RuntimeException e){host="확인 불가";}
  String[] types={"없음","웹 연결 실패","웹 HTTP 오류","웹 인증서 오류","다른 도메인 이동","회차 조회 연결 실패","회차 조회 HTTP 오류","회차 조회 인증서 오류","본문 이미지 미표시","본문 상태 확인 실패","본문 이미지 로드 실패"};
  String type=stage>=0&&stage<types.length?types[stage]:"확인 불가";
  boolean coded=stage==CONNECT||stage==HTTP||stage==API_CONNECT||stage==API_HTTP;
  String err=type+(coded && code>=-10000 && code<=9999 ? " ("+code+")" : "");
  String apiStatus=api<0?"미확인":api==0?"미감지":api==1?"조회 관측(코드 미확인)":api>=100&&api<=599?"HTTP "+api:"확인 불가";
  String images=total<0||good<0||bad<0?"미확인":Math.min(good,1000)+"장 표시 / "+Math.min(total,1000)+"장 감지 / "+Math.min(bad,1000)+"장 실패";
  return "클릭뷰어 쿡마나 진단\n앱: 1.0.80 (80)\nAndroid API: "+androidApiLabel()+"\n쿡마나 도메인: "+host+"\n회차 경로·ID: 비공개\n회차 조회: "+apiStatus+"\n본문 이미지 후보(사이트 영역 기준): "+images+"\n상태/오류: "+err+"\nWebView: 사용 중\nJavaScript: "+on(js)+"\nDOM 저장소: "+on(dom)+"\nFirecrawl API 키: "+(keyFile?"설정됨(저장 파일 존재)":"미설정");
 }
 // replaced by explicit API number overload so JVM tests need no Android runtime.
 private static String androidApiLabel(){return "아래 확인";}
 static String reportForAndroid(String domain,int code,int api,int total,int good,int bad,int stage,boolean js,boolean dom,boolean keyFile,int sdk){
  return report(domain,code,api,total,good,bad,stage,js,dom,keyFile).replace("Android API: 아래 확인","Android API: "+(sdk>0&&sdk<1000?Integer.toString(sdk):"미확인"));
 }
 private static String on(boolean b){return b?"켜짐":"꺼짐";}
}
