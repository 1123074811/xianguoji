package com.xianguoji.server.module.promo.service;

import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.module.promo.dto.GroupBuyLaunchDto;
import com.xianguoji.server.module.promo.vo.GroupBuyActivityVO;
import com.xianguoji.server.module.promo.vo.GroupBuyInstanceVO;

import java.util.Map;

public interface GroupBuyService {

    PageVO<GroupBuyActivityVO> getGroupBuyPage(Integer page, Integer size);

    PageVO<GroupBuyActivityVO> getAdminGroupBuyPage(Integer page, Integer size, Integer status);

    Long launch(Long uid, GroupBuyLaunchDto dto);

    Long join(Long uid, Long instanceId, com.xianguoji.server.module.promo.dto.GroupBuyJoinDto dto);

    GroupBuyInstanceVO getInstanceDetail(Long instanceId);

    GroupBuyInstanceVO getInstanceByShareCode(String shareCode);

    GroupBuyActivityVO getActivityByProduct(Long productId);

    void lockForOrder(String orderNo);
    void onPaid(Long instanceId);
    void leave(Long instanceId, Long orderId, Long userId);
    void requireSuccess(Long instanceId);
    String orderNumber(Long instanceId,Long uid);
    java.util.Map<String,Object> quote(Long activityId, int deliveryType);
    void scanExpiredInstances();

    void scanExpiredActivities();

    Map<String, Object> getStats();
}
