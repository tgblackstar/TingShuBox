package com.tingshubox.app;

import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.HttpDataSource;
import java.io.*;
import java.net.*;
import javax.net.ssl.SSLException;

/** UI strings are deliberately separate from errors that might contain signed URLs. */
final class PlaybackIssue {
    static String describe(PlaybackException error){
        Throwable cause=error;
        for(int i=0;i<12&&cause!=null;i++,cause=cause.getCause()){
            if(cause instanceof LianPage.Failure)return cause.getMessage();
            if(cause instanceof OnlineCatalog.Verify)return "书源需要验证";
            if(cause instanceof SocketTimeoutException)return "连接超时";
            if(cause instanceof UnknownHostException||cause instanceof ConnectException)return "音频连接失败";
            if(cause instanceof SSLException)return "安全连接失败";
            if(cause instanceof HttpDataSource.InvalidResponseCodeException)
                return status(((HttpDataSource.InvalidResponseCodeException)cause).responseCode);
            String m=String.valueOf(cause.getMessage());
            if(m.matches("(?:音频返回 |网络返回 |书源返回 )[0-9]{3}"))
                return status(Integer.parseInt(m.substring(m.length()-3)));
            if(m.contains("返回了网页"))return "书源返回网页";
            if(m.contains("未获得公开音频")||m.contains("未返回可用音频")||m.contains("暂无受支持"))return "未找到音频";
        }
        int code=error.errorCode;
        if(code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)return "连接超时";
        if(code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)return "网络连接失败";
        if(code>=3000&&code<4000)return "音频格式异常";
        if(code>=4000&&code<5000)return "音频解码失败";
        if(code>=5000&&code<6000)return "音频输出失败";
        return "播放失败";
    }
    private static String status(int code){
        if(code==404||code==410)return "音频失效 "+code;
        if(code==401||code==403)return "访问受限 "+code;
        if(code==429)return "请求过多 429";
        return "书源响应 "+code;
    }
}
