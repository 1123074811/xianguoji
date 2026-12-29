package com.xianguoji.server.module.catalog.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.catalog.entity.Banner;
import com.xianguoji.server.module.catalog.entity.Category;
import com.xianguoji.server.module.catalog.entity.HotSearch;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductImage;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.BannerMapper;
import com.xianguoji.server.module.catalog.mapper.CategoryMapper;
import com.xianguoji.server.module.catalog.mapper.HotSearchMapper;
import com.xianguoji.server.module.catalog.mapper.ProductImageMapper;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;
import com.xianguoji.server.common.util.StockRedisHelper;
import com.xianguoji.server.common.websocket.WsNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Tag(name = "分类/商品管理-商家端")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminCatalogController {

    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final CategoryMapper categoryMapper;
    private final com.xianguoji.server.module.catalog.service.Inventory inventory;

    @AdminRequired(roles={"owner","admin"}) @PostMapping("/inventory")
    public R<Void> adjust(@RequestBody com.xianguoji.server.module.catalog.service.Inventory.Change change) {
        inventory.adjust(change);
        return R.ok();
    }

    @AdminRequired(roles={"owner","admin"}) @GetMapping("/inventory")
    public R<?> inventory(@RequestParam long productId, @RequestParam(defaultValue="0") long before) {
        return R.ok(Map.of("skus", db.queryForList("""
            SELECT id,spec_name name,stock FROM product_sku WHERE product_id=? AND status=1 ORDER BY id
            """,productId), "entries",db.queryForList("""
            SELECT e.id,s.spec_name name,e.kind,e.delta,e.balance,e.batch,e.expiry,e.note,
                   DATE_FORMAT(e.created_at,'%Y-%m-%d %H:%i') stamp
            FROM stock_entry e JOIN product_sku s ON e.sku_id=s.id
            WHERE s.product_id=? AND (?=0 OR e.id<?) ORDER BY e.id DESC LIMIT 20
            """,productId,before,before), "alerts", db.queryForList("""
            SELECT s.spec_name name,e.batch,e.expiry,DATEDIFF(e.expiry,CURDATE()) days
            FROM stock_entry e JOIN product_sku s ON e.sku_id=s.id
            WHERE s.product_id=? AND e.expiry BETWEEN CURDATE()-INTERVAL 7 DAY AND CURDATE()+INTERVAL 3 DAY
            ORDER BY e.expiry
            """,productId)));
    }

    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductImageMapper productImageMapper;
    private final BannerMapper bannerMapper;
    private final HotSearchMapper hotSearchMapper;
    private final StockRedisHelper stockRedisHelper;
    private final WsNotificationService wsNotificationService;

    // ===== 分类 =====
    @Operation(summary = "分类列表")
    @GetMapping("/category/list")
    @AdminRequired
    public R<List<Category>> categoryList() {
        return R.ok(categoryMapper.selectList(new LambdaQueryWrapper<Category>().orderByAsc(Category::getSort)));
    }

    @Operation(summary = "新增分类")
    @PostMapping("/category")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "category", allEntries = true)
    public R<Void> addCategory(@jakarta.validation.Valid @RequestBody Category dto) {
        categoryMapper.insert(dto);
        return R.ok();
    }

    @Operation(summary = "更新分类")
    @PutMapping("/category/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "category", allEntries = true)
    public R<Void> updateCategory(@PathVariable Long id, @jakarta.validation.Valid @RequestBody Category dto) {
        dto.setId(id);
        categoryMapper.updateById(dto);
        return R.ok();
    }

    @Operation(summary = "删除分类")
    @DeleteMapping("/category/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "category", allEntries = true)
    public R<Void> deleteCategory(@PathVariable Long id) {
        categoryMapper.deleteById(id);
        return R.ok();
    }

    // ===== 商品 =====
    @Operation(summary = "商品分页(商家端)")
    @GetMapping("/product/page")
    @AdminRequired
    public R<PageVO<Product>> productPage(@RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) Long categoryId,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") Integer page,
                                            @RequestParam(defaultValue = "20") Integer size) {
        LambdaQueryWrapper<Product> wrapper = ProductMapper.paidProducts();
        if (status != null) wrapper.eq(Product::getStatus, status);
        if (categoryId != null && categoryId > 0) wrapper.eq(Product::getCategoryId, categoryId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(c -> c.like(Product::getName, kw)
                    .or().like(Product::getSubtitle, kw));
        }
        wrapper.orderByDesc(Product::getCreatedAt);
        var p = productMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(page, size), wrapper);
        return R.ok(new PageVO<>(p.getTotal(), p.getRecords(), page, size));
    }

    private static void check(boolean valid) {
        if (!valid) throw new BizException(ResultCode.PARAM_ERROR,"请核对商品名称、规格、价格、库存与图片");
    }

    private static void validateProduct(Map<String,Object> body,boolean create) {
        for (var entry:Map.of("name",128,"subtitle",128,"mainImage",255,"videoUrl",255,"description",50000).entrySet()) {
            Object value=body.get(entry.getKey());
            if (value!=null) check(value instanceof String s && s.length()<=entry.getValue());
        }
        if (create || body.containsKey("name")) check(body.get("name") instanceof String s && !s.isBlank());
        if (create || body.containsKey("categoryId")) check(String.valueOf(body.get("categoryId")).matches("[1-9][0-9]{0,17}"));
        for (String field:List.of("isRecommend","supportDelivery","supportPickup","status"))
            if (body.get(field)!=null) check(body.get(field) instanceof Integer n && n>=0 && n<=("status".equals(field)?3:1));
        if (body.containsKey("images")) {
            check(body.get("images") instanceof List<?> list && list.size()<=50);
            for (Object item:(List<?>)body.get("images")) {
                check(item instanceof Map<?,?> row && row.get("url") instanceof String url && !url.isBlank() && url.length()<=255
                        && (row.get("type")==null || row.get("type") instanceof Integer i && i>=1 && i<=2));
            }
        }
        if (create || body.containsKey("skus")) {
            check(body.get("skus") instanceof List<?> list && !list.isEmpty() && list.size()<=100);
            for (Object item:(List<?>)body.get("skus")) {
                check(item instanceof Map<?,?>);
                var row=(Map<?,?>)item;
                check(row.get("specName") instanceof String name && !name.isBlank() && name.length()<=64);
                check(row.get("stock")==null || row.get("stock") instanceof Integer n && n>=0 && n<=1000000);
                check(row.get("isDefault")==null || row.get("isDefault") instanceof Integer n && (n==0 || n==1));
                check(row.get("skuCode")==null || row.get("skuCode") instanceof String code && code.length()<=64);
                for (String field:List.of("price","originalPrice","costPrice")) {
                    if (row.get(field)==null && !field.equals("price")) continue;
                    String price=String.valueOf(row.get(field));
                    check(price.matches("[0-9]{1,8}([.][0-9]{1,2})?"));
                    if (field.equals("price")) check(new BigDecimal(price).signum()>0);
                }
            }
        }
    }

    @Operation(summary = "新增商品")
    @PostMapping("/product")
    @AdminRequired(roles={"owner","admin"})
    @Transactional(rollbackFor = Exception.class)
    public R<Map<String, Long>> addProduct(@RequestBody Map<String, Object> body) {
        validateProduct(body,true);
        Product product = new Product();
        product.setName((String) body.get("name"));
        product.setSubtitle((String) body.get("subtitle"));
        product.setCategoryId(Long.valueOf(body.get("categoryId").toString()));
        product.setMainImage((String) body.get("mainImage"));
        product.setVideoUrl((String) body.get("videoUrl"));
        product.setDescription(com.xianguoji.server.common.security.RichTextSanitizer.clean((String)body.get("description")));
        product.setIsRecommend(body.get("isRecommend") != null ? (Integer) body.get("isRecommend") : 0);
        product.setSupportDelivery(body.get("supportDelivery") != null ? (Integer) body.get("supportDelivery") : 1);
        product.setSupportPickup(body.get("supportPickup") != null ? (Integer) body.get("supportPickup") : 1);
        product.setStatus(body.get("status") != null ? (Integer) body.get("status") : 1);
        product.setSales(0);
        product.setSort(0);
        productMapper.insert(product);

        // Evict recommend cache when new product added
        // SKU
        List<Map<String, Object>> skus = (List<Map<String, Object>>) body.get("skus");
        if (skus != null) {
            for (Map<String, Object> s : skus) {
                ProductSku sku = new ProductSku();
                sku.setProductId(product.getId());
                sku.setSpecName((String) s.get("specName"));
                sku.setSkuCode((String) s.get("skuCode"));
                sku.setPrice(new BigDecimal(s.get("price").toString()));
                sku.setOriginalPrice(s.get("originalPrice") != null ? new BigDecimal(s.get("originalPrice").toString()) : null);
                sku.setCostPrice(s.get("costPrice") != null ? new BigDecimal(s.get("costPrice").toString()) : null);
                sku.setStock(s.get("stock") != null ? (Integer) s.get("stock") : 0);
                sku.setIsDefault(s.get("isDefault") != null ? (Integer) s.get("isDefault") : 0);
                sku.setStatus(1);
                skuMapper.insert(sku);
                // Redis 库存预热
                stockRedisHelper.setStock(sku.getId(), sku.getStock());
            }
        }

        // 图片
        List<Map<String, Object>> images = (List<Map<String, Object>>) body.get("images");
        if (images != null) {
            int sort = 0;
            for (Map<String, Object> img : images) {
                ProductImage pi = new ProductImage();
                pi.setProductId(product.getId());
                pi.setUrl((String) img.get("url"));
                pi.setType(img.get("type") != null ? (Integer) img.get("type") : 1);
                pi.setSort(sort++);
                productImageMapper.insert(pi);
            }
        }

        // 同步冗余字段
        syncProductFields(product.getId());
        notifyIfStockWarn(product.getId());
        return R.ok(Map.of("id", product.getId()));
    }

    @CacheEvict(value = {"product", "recommend"}, allEntries = true)
    public void evictProductAndRecommend() {
        // placeholder - evictions triggered via annotations on CRUD methods
    }

    @Operation(summary = "编辑商品")
    @PutMapping("/product/{id}")
    @AdminRequired(roles={"owner","admin"})
    @Transactional(rollbackFor = Exception.class)
    public R<Void> updateProduct(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        validateProduct(body,false);
        var current = skuMapper.selectList(new LambdaQueryWrapper<ProductSku>()
                .eq(ProductSku::getProductId,id).last("FOR UPDATE"));
        Product product = productMapper.selectOne(new LambdaQueryWrapper<Product>().eq(Product::getId,id).last("FOR UPDATE"));
        if (product == null) throw new BizException(ResultCode.NOT_FOUND);
        if (body.get("name") != null) product.setName((String) body.get("name"));
        if (body.get("subtitle") != null) product.setSubtitle((String) body.get("subtitle"));
        if (body.get("categoryId") != null) product.setCategoryId(Long.valueOf(body.get("categoryId").toString()));
        if (body.get("mainImage") != null) product.setMainImage((String) body.get("mainImage"));
        if (body.get("description") != null) product.setDescription(com.xianguoji.server.common.security.RichTextSanitizer.clean((String)body.get("description")));
        if (body.get("videoUrl") != null) product.setVideoUrl((String) body.get("videoUrl"));
        if (body.get("isRecommend") != null) product.setIsRecommend((Integer) body.get("isRecommend"));
        if (body.get("supportDelivery") != null) product.setSupportDelivery((Integer) body.get("supportDelivery"));
        if (body.get("supportPickup") != null) product.setSupportPickup((Integer) body.get("supportPickup"));
        if (body.get("status") != null) product.setStatus((Integer) body.get("status"));
        productMapper.updateById(product);

        // Evict product detail cache
        // 更新图片: 先删后增
        if (body.containsKey("images")) {
            productImageMapper.delete(new LambdaQueryWrapper<ProductImage>().eq(ProductImage::getProductId, id));
            List<Map<String, Object>> images = (List<Map<String, Object>>) body.get("images");
            if (images != null) {
                int sort = 0;
                for (Map<String, Object> img : images) {
                    ProductImage pi = new ProductImage();
                    pi.setProductId(id);
                    pi.setUrl((String) img.get("url"));
                    pi.setType(img.get("type") != null ? (Integer) img.get("type") : 1);
                    pi.setSort(sort++);
                    productImageMapper.insert(pi);
                }
            }
        }

        // 保留原规格主键和实时库存。已有订单、活动或库存流水的规格不能直接删除。
        if (body.containsKey("skus")) {
            List<Map<String, Object>> skus = (List<Map<String, Object>>) body.get("skus");
            if (skus == null || skus.isEmpty()) throw new BizException(ResultCode.PARAM_ERROR,"请保留至少一个规格");
            var remaining = new java.util.HashMap<Long,ProductSku>();
            current.forEach(sku -> remaining.put(sku.getId(),sku));
            for (var row : skus) {
                boolean fresh = row.get("id")==null;
                ProductSku sku = fresh ? new ProductSku() : remaining.remove(Long.valueOf(row.get("id").toString()));
                if (sku==null) throw new BizException(ResultCode.CONFLICT,"规格已变化，请刷新");
                sku.setProductId(id);
                sku.setSpecName((String)row.get("specName"));
                sku.setPrice(new BigDecimal(row.get("price").toString()));
                sku.setOriginalPrice(row.get("originalPrice")==null ? null : new BigDecimal(row.get("originalPrice").toString()));
                sku.setIsDefault((Integer)row.getOrDefault("isDefault",0));
                if (fresh) {
                    sku.setStock((Integer)row.getOrDefault("stock",0));
                    if (sku.getStock()<0) throw new BizException(ResultCode.PARAM_ERROR);
                    sku.setStatus(1);
                    skuMapper.insert(sku);
                    stockRedisHelper.setStock(sku.getId(),sku.getStock());
                } else {
                    skuMapper.updateById(sku);
                }
            }
            for (var old : remaining.values()) {
                Long key=old.getId();
                if (old.getStock()!=0 || db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM order_item WHERE sku_id=?)
                        OR EXISTS(SELECT 1 FROM cart_item WHERE sku_id=?)
                        OR EXISTS(SELECT 1 FROM group_buy_activity WHERE sku_id=?)
                        OR EXISTS(SELECT 1 FROM stock_entry WHERE sku_id=?)
                    """, Integer.class,key,key,key,key)!=0)
                    throw new BizException(ResultCode.CONFLICT,"仍有库存或关联记录，不能删除规格");
                skuMapper.deleteById(key);
            }
            syncProductFields(id);
            notifyIfStockWarn(id);
        }
        return R.ok();
    }

    @Operation(summary = "上下架")
    @CacheEvict(value = {"product", "recommend"}, key = "#id")
    @PutMapping("/product/{id}/status")
    @AdminRequired(roles={"owner","admin"})
    public R<Void> updateProductStatus(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        Product p = new Product();
        p.setId(id);
        check(body.get("status")!=null && body.get("status")>=0 && body.get("status")<=3);
        p.setStatus(body.get("status"));
        productMapper.updateById(p);
        // Also evict if status changed between on/off shelf
        return R.ok();
    }

    @Operation(summary = "复制商品")
    @PostMapping("/product/{id}/copy")
    @AdminRequired(roles={"owner","admin"})
    @Transactional(rollbackFor = Exception.class)
    public R<Void> copyProduct(@PathVariable Long id) {
        Product src = productMapper.selectById(id);
        if (src == null) throw new BizException(ResultCode.NOT_FOUND);
        src.setId(null);
        src.setName(src.getName() + "(副本)");
        src.setStatus(0);
        src.setSales(0);
        productMapper.insert(src);

        List<ProductSku> skus = skuMapper.selectList(new LambdaQueryWrapper<ProductSku>().eq(ProductSku::getProductId, id));
        for (ProductSku s : skus) {
            s.setId(null);
            s.setProductId(src.getId());
            s.setSales(0);
            skuMapper.insert(s);
            // Redis 库存预热
            stockRedisHelper.setStock(s.getId(), s.getStock());
        }
        return R.ok();
    }

    // ===== Banner =====
    @Operation(summary = "Banner列表")
    @GetMapping("/banner/list")
    @AdminRequired
    public R<List<Banner>> bannerList() {
        return R.ok(bannerMapper.selectList(new LambdaQueryWrapper<Banner>().orderByAsc(Banner::getSort)));
    }

    @Operation(summary = "新增Banner")
    @PostMapping("/banner")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "banner", allEntries = true)
    public R<Void> addBanner(@jakarta.validation.Valid @RequestBody Banner dto) {
        bannerMapper.insert(dto);
        return R.ok();
    }

    @Operation(summary = "更新Banner")
    @PutMapping("/banner/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "banner", allEntries = true)
    public R<Void> updateBanner(@PathVariable Long id, @jakarta.validation.Valid @RequestBody Banner dto) {
        dto.setId(id);
        bannerMapper.updateById(dto);
        return R.ok();
    }

    @Operation(summary = "删除Banner")
    @DeleteMapping("/banner/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "banner", allEntries = true)
    public R<Void> deleteBanner(@PathVariable Long id) {
        bannerMapper.deleteById(id);
        return R.ok();
    }

    // ===== 热门搜索 =====
    @Operation(summary = "热门搜索列表")
    @GetMapping("/hot-search/list")
    @AdminRequired
    public R<List<HotSearch>> hotSearchList() {
        return R.ok(hotSearchMapper.selectList(new LambdaQueryWrapper<HotSearch>().orderByAsc(HotSearch::getSort)));
    }

    @Operation(summary = "新增热门搜索")
    @PostMapping("/hot-search")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "hotSearch", allEntries = true)
    public R<Void> addHotSearch(@jakarta.validation.Valid @RequestBody HotSearch dto) {
        hotSearchMapper.insert(dto);
        return R.ok();
    }

    @Operation(summary = "更新热门搜索")
    @PutMapping("/hot-search/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "hotSearch", allEntries = true)
    public R<Void> updateHotSearch(@PathVariable Long id, @jakarta.validation.Valid @RequestBody HotSearch dto) {
        dto.setId(id);
        hotSearchMapper.updateById(dto);
        return R.ok();
    }

    @Operation(summary = "删除热门搜索")
    @DeleteMapping("/hot-search/{id}")
    @AdminRequired(roles={"owner","admin"})
    @CacheEvict(value = "hotSearch", allEntries = true)
    public R<Void> deleteHotSearch(@PathVariable Long id) {
        hotSearchMapper.deleteById(id);
        return R.ok();
    }

    private void syncProductFields(Long productId) {
        Product p = new Product();
        p.setId(productId);
        p.setMinPrice(skuMapper.selectMinPrice(productId));
        p.setMaxPrice(skuMapper.selectMaxPrice(productId));
        p.setTotalStock(skuMapper.selectTotalStock(productId));
        productMapper.updateById(p);
    }

    private void notifyIfStockWarn(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null || product.getStatus() == null || product.getStatus() != 1) return;
        if (product.getTotalStock() == null || product.getStockWarnThreshold() == null) return;
        if (product.getTotalStock() <= product.getStockWarnThreshold()) {
            wsNotificationService.notifyStockWarn(product.getId(), product.getName(), product.getTotalStock(), product.getStockWarnThreshold());
        }
    }
}
