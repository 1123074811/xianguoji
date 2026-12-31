package com.xianguoji.server.module.payment;

import java.util.List;
import java.util.Map;

/** Values are integer CNY cents. Only a verified, final PAID result can change the ledger. */
public interface PaymentChannel {
    record Request(String ref, long cents, String parent, long total, String openid, String orderNo, long expires) {
        public Request(String ref, long cents) { this(ref,cents,"",0,null,null,0); }
    }
    record Result(String ref, long cents, String parent, String state, String trade, Map<String,String> launch) {
        public Result(String ref,long cents,String parent,String state,String trade) {
            this(ref,cents,parent,state,trade,Map.of());
        }
        public boolean paid() { return "PAID".equals(state); }
        public boolean closed() { return "CLOSED".equals(state); }
    }
    String name();
    Result start(Request req);
    Result query(Request req);
    Result close(Request req);
    Result refund(Request req);
    default List<Result> bill() { throw new UnsupportedOperationException("渠道账单未配置"); }
}
