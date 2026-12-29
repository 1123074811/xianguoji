package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequiredArgsConstructor
public class LoyaltyController {
    private final JdbcTemplate db;
    record Gift(int id,String name,int cost,int amount,int minimum,int threshold,Integer stock,int enabled,int revision){}
    record Level(int id,String name,int threshold,String benefit){}
    private static final List<Level> DEFAULTS=List.of(new Level(1,"新芽会员",0,"积分兑换"),
        new Level(2,"青果会员",300,"青果专享兑换"),new Level(3,"金果会员",600,"金果专享兑换"));
    private static final List<Gift> GIFTS=List.of(new Gift(1,"5 元无门槛券",100,5,0,0,null,1,1),
        new Gift(2,"满 59 减 10 元券",180,10,59,300,null,1,1),new Gift(3,"满 99 减 20 元券",320,20,99,600,null,1,1));
    private void check(boolean ok){
        if(!ok)throw new BizException(ResultCode.CONFLICT,"请核对等级、券配置或剩余库存，刷新后重试");
    }
    List<Level> levels(){
        List<Level> rows=db.query("SELECT * FROM member_rule ORDER BY id",(rs,i)->new Level(rs.getInt("id"),rs.getString("name"),rs.getInt("threshold"),rs.getString("benefit")));
        return rows.isEmpty()?DEFAULTS:rows;
    }
    List<Gift> gifts(boolean admin){
        List<Gift> list=db.query("SELECT * FROM member_gift ORDER BY id",(rs,i)->new Gift(rs.getInt("id"),rs.getString("name"),rs.getInt("cost"),
            rs.getInt("amount"),rs.getInt("minimum"),rs.getInt("threshold"),rs.getObject("stock",Integer.class),rs.getInt("enabled"),rs.getInt("revision")));
        if(list.isEmpty())list=GIFTS;
        return admin?list:list.stream().filter(g->g.enabled==1).toList();
    }
    Gift take(int index,Integer id,Integer revision){
        var choices=gifts(false);
        check(index>=0&&index<choices.size());
        Gift g=choices.get(index);
        check((id==null&&revision==null&&g.revision==1)||(id!=null&&id==g.id&&revision!=null&&revision==g.revision));
        var rows=db.queryForList("SELECT stock,revision,enabled FROM member_gift WHERE id=? FOR UPDATE",g.id);
        if(!rows.isEmpty()){
            var row=rows.get(0);
            check(((Number)row.get("revision")).intValue()==g.revision && ((Number)row.get("enabled")).intValue()==1);
            if(row.get("stock")!=null)check(db.update("UPDATE member_gift SET stock=stock-1,revision=revision+1 WHERE id=? AND stock>0",g.id)==1);
        }
        return g;
    }
    @AdminRequired(roles={"owner","admin"}) @GetMapping("/api/admin/loyalty")
    public R<?> config(){return R.ok(Map.of("levels",levels(),"gifts",gifts(true)));}

    @AdminRequired(roles={"owner","admin"}) @Transactional @PostMapping("/api/admin/loyalty/levels")
    public R<?> saveLevels(@RequestBody List<Level> rows){
        check(rows.size()==3 && rows.get(0).threshold==0);
        int last=-1;
        for(int i=0;i<3;i++){
            Level row=rows.get(i);
            check(row.id==i+1 && row.threshold>last && row.name!=null&&!row.name.isBlank() && row.name.length()<=20 &&
                row.benefit!=null&&!row.benefit.isBlank()&&row.benefit.length()<=100);
            last=row.threshold;
            db.update("INSERT INTO member_rule VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE name=VALUES(name),threshold=VALUES(threshold),benefit=VALUES(benefit)",
                row.id,row.name,row.threshold,row.benefit);
        }
        return R.ok();
    }

    @AdminRequired(roles={"owner","admin"}) @Transactional @PostMapping("/api/admin/loyalty/gift")
    public R<?> saveGift(@RequestBody Gift g){
        check(g.name!=null&&!g.name.isBlank()&&g.name.length()<=50&&g.amount>0&&g.amount<=99999&&g.minimum>=0&&g.minimum<=99999
                &&g.threshold>=0&&g.cost>0&&(g.stock==null||g.stock>=0)&&(g.enabled==0||g.enabled==1));
        if(db.queryForObject("SELECT COUNT(*) FROM member_gift",Integer.class)==0)
            for(Gift x:GIFTS)db.update("INSERT IGNORE INTO member_gift VALUES(?,?,?,?,?,?,NULL,1,1)",x.id,x.name,x.cost,x.amount,x.minimum,x.threshold);
        if(g.id==0)db.update("INSERT INTO member_gift(name,cost,amount,minimum,threshold,stock,enabled) VALUES(?,?,?,?,?,?,?)",
                g.name,g.cost,g.amount,g.minimum,g.threshold,g.stock,g.enabled);
        else check(db.update("UPDATE member_gift SET name=?,cost=?,amount=?,minimum=?,threshold=?,stock=?,enabled=?,revision=revision+1 WHERE id=? AND revision=?",
                g.name,g.cost,g.amount,g.minimum,g.threshold,g.stock,g.enabled,g.id,g.revision)==1);
        return R.ok();
    }
}
