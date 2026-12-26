package com.xianguoji.server.module.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.review.entity.Review;
import org.apache.ibatis.annotations.Mapper;

import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReviewMapper extends BaseMapper<Review> {
    @Select("""
        SELECT COUNT(*) AS totalCount, ROUND(AVG(rating),2) AS avgRating,
               COUNT(CASE WHEN rating>=4 THEN 1 END) AS goodCount,
               COUNT(CASE WHEN rating=3 THEN 1 END) AS middleCount,
               COUNT(CASE WHEN rating<=2 THEN 1 END) AS badCount,
               COUNT(CASE WHEN JSON_LENGTH(images)>0 THEN 1 END) AS withImageCount
        FROM review WHERE product_id=#{id} AND is_hidden=0
        """)
    com.xianguoji.server.module.review.vo.ReviewSummaryVO summary(Long id);
}
