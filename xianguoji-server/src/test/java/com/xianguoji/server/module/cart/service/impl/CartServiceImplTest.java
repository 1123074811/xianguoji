package com.xianguoji.server.module.cart.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.cart.dto.CartAddDto;
import com.xianguoji.server.module.cart.dto.CartSelectedDto;
import com.xianguoji.server.module.cart.entity.CartItem;
import com.xianguoji.server.module.cart.mapper.CartItemMapper;
import com.xianguoji.server.module.cart.service.CartService;
import com.xianguoji.server.module.cart.vo.CartListVO;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;
import com.xianguoji.server.module.promo.entity.PromotionRule;
import com.xianguoji.server.module.promo.mapper.PromotionRuleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * TC-UT-CART-001: CartService.addItem 同SKU累加，超库存拒绝
 * TC-UT-CART-002: CartService.addItem SKU已下架
 */
@ExtendWith(MockitoExtension.class)
class CartServiceImplTest {

    @Mock
    private CartItemMapper cartItemMapper;

    @Mock
    private ProductSkuMapper skuMapper;

    @Mock
    private ProductMapper productMapper;

    @Mock
    private PromotionRuleMapper promotionRuleMapper;

    @InjectMocks
    private CartServiceImpl cartService;

    private Long testUserId = 1L;
    private Long testSkuId = 1L;
    private Long testProductId = 1L;

    /**
     * TC-UT-CART-001: 同SKU累加
     */
    @Test
    void addToCart_shouldAccumulateQuantity_whenSkuAlreadyExistsInCart() {
        // Arrange
        CartAddDto dto = new CartAddDto();
        dto.setSkuId(testSkuId);
        dto.setQuantity(3);

        ProductSku sku = new ProductSku();
        sku.setId(testSkuId);
        sku.setProductId(testProductId);
        sku.setStock(5);
        sku.setStatus(1);
        Product product = new Product();
        product.setStatus(1);
        when(productMapper.selectById(testProductId)).thenReturn(product);

        when(skuMapper.selectById(testSkuId)).thenReturn(sku);
        when(cartItemMapper.lockedQuantity(testUserId, testSkuId)).thenReturn(5);
        cartService.addToCart(testUserId, dto);
        verify(cartItemMapper).increment(testUserId, testProductId, testSkuId, 3);
        verify(cartItemMapper).lockedQuantity(testUserId, testSkuId);
    }

    /**
     * TC-UT-CART-001: 新SKU添加到购物车
     */
    @Test
    void addToCart_shouldInsertNewItem_whenSkuNotExistsInCart() {
        // Arrange
        CartAddDto dto = new CartAddDto();
        dto.setSkuId(testSkuId);
        dto.setQuantity(2);

        ProductSku sku = new ProductSku();
        sku.setId(testSkuId);
        sku.setProductId(testProductId);
        sku.setStock(5);
        sku.setStatus(1);
        Product product = new Product();
        product.setStatus(1);
        when(productMapper.selectById(testProductId)).thenReturn(product);

        when(skuMapper.selectById(testSkuId)).thenReturn(sku);
        when(cartItemMapper.lockedQuantity(testUserId, testSkuId)).thenReturn(2);
        cartService.addToCart(testUserId, dto);
        verify(cartItemMapper).increment(testUserId, testProductId, testSkuId, 2);
    }

    /**
     * TC-UT-CART-002: SKU不存在
     */
    @Test
    void addToCart_shouldThrowException_whenSkuNotExists() {
        // Arrange
        CartAddDto dto = new CartAddDto();
        dto.setSkuId(999L);
        dto.setQuantity(1);

        when(skuMapper.selectById(999L)).thenReturn(null);

        // Act & Assert
        BizException exception = assertThrows(BizException.class, () -> cartService.addToCart(testUserId, dto));
        assertEquals(ResultCode.NOT_FOUND, exception.getResultCode());
        assertTrue(exception.getMessage().contains("SKU不存在"));
    }

    /**
     * 测试更新数量
     */
    @Test
    void updateQuantity_shouldUpdate_whenItemExistsAndBelongsToUser() {
        // Arrange
        Long cartId = 1L;
        Integer newQuantity = 5;

        CartItem item = new CartItem();
        item.setId(cartId);
        item.setUserId(testUserId);
        item.setQuantity(2);
        item.setSelected(1);

        when(cartItemMapper.selectById(cartId)).thenReturn(item);

        // Act
        item.setSkuId(testSkuId);
        ProductSku sku = new ProductSku();
        sku.setStock(newQuantity);
        item.setProductId(testProductId);
        sku.setProductId(testProductId);
        sku.setStatus(1);
        Product product = new Product();
        product.setId(testProductId);
        product.setStatus(1);
        when(productMapper.selectById(testProductId)).thenReturn(product);
        when(skuMapper.selectById(testSkuId)).thenReturn(sku);
        cartService.updateQuantity(testUserId, cartId, newQuantity);

        // Assert
        verify(cartItemMapper).updateById(argThat(i -> i.getQuantity().equals(newQuantity) && i.getSelected() == null));
    }

    /**
     * 测试更新数量 - 购物车项不存在
     */
    @Test
    void updateQuantity_shouldThrowException_whenItemNotExists() {
        // Arrange
        Long cartId = 1L;
        when(cartItemMapper.selectById(cartId)).thenReturn(null);

        // Act & Assert
        BizException exception = assertThrows(BizException.class, () -> 
            cartService.updateQuantity(testUserId, cartId, 5));
        assertEquals(ResultCode.NOT_FOUND, exception.getResultCode());
    }

    /**
     * 测试更新数量 - 越权（不属于当前用户）
     */
    @Test
    void updateQuantity_shouldThrowException_whenItemBelongsToOtherUser() {
        // Arrange
        Long cartId = 1L;
        Long otherUserId = 999L;

        CartItem item = new CartItem();
        item.setId(cartId);
        item.setUserId(otherUserId);

        when(cartItemMapper.selectById(cartId)).thenReturn(item);

        // Act & Assert
        BizException exception = assertThrows(BizException.class, () -> 
            cartService.updateQuantity(testUserId, cartId, 5));
        assertEquals(ResultCode.NOT_FOUND, exception.getResultCode());
    }

    /**
     * 测试更新选中状态
     */
    @Test
    void updateSelected_shouldUpdateSelectedStatus() {
        // Arrange
        var config = new com.baomidou.mybatisplus.core.MybatisConfiguration();
        var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(config, "cart-test");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, CartItem.class);
        CartSelectedDto dto = new CartSelectedDto();
        dto.setIds(Arrays.asList(1L, 2L, 3L));
        dto.setSelected(1);

        // Act
        cartService.updateSelected(testUserId, dto);

        // Assert
        verify(cartItemMapper).update(isNull(), any());
    }

    /**
     * 测试删除购物车项
     */
    @Test
    void deleteItem_shouldDelete_whenItemBelongsToUser() {
        // Arrange
        Long cartId = 1L;

        // Act
        cartService.deleteItem(testUserId, cartId);

        // Assert
        verify(cartItemMapper).delete(any(LambdaQueryWrapper.class));
    }

    /**
     * 测试清空购物车
     */
    @Test
    void clearCart_shouldDeleteAllItemsForUser() {
        // Act
        cartService.clearCart(testUserId);

        // Assert
        verify(cartItemMapper).delete(any(LambdaQueryWrapper.class));
    }

    /**
     * 测试获取购物车数量
     */
    @Test
    void getCartCount_shouldReturnCount() {
        // Arrange
        when(cartItemMapper.quantitySum(testUserId)).thenReturn(3);

        // Act
        int count = cartService.getCartCount(testUserId);

        // Assert
        assertEquals(3, count);
    }

    /**
     * 测试获取购物车列表 - 空购物车
     */
    @Test
    void getCartList_shouldReturnEmptyCart_whenUserHasNoItems() {
        // Arrange
        when(cartItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());


        // Act
        CartListVO result = cartService.getCartList(testUserId);

        // Assert
        assertNotNull(result);
        assertTrue(result.getItems().isEmpty());
        assertEquals(BigDecimal.ZERO, result.getTotalAmount());
        assertEquals(BigDecimal.ZERO, result.getDiscountAmount());
    }

    /**
     * 测试获取购物车列表 - 有商品
     */
    @Test
    void getCartList_shouldReturnCartWithItems() {
        // Arrange
        CartItem item = new CartItem();
        item.setId(1L);
        item.setUserId(testUserId);
        item.setProductId(testProductId);
        item.setSkuId(testSkuId);
        item.setQuantity(2);
        item.setSelected(1);

        ProductSku sku = new ProductSku();
        sku.setId(testSkuId);
        sku.setProductId(testProductId);
        sku.setPrice(new BigDecimal("29.90"));
        sku.setSpecName("500g");
        sku.setStock(100);

        Product product = new Product();
        product.setId(testProductId);
        product.setName("测试商品");
        product.setMainImage("http://example.com/image.jpg");
        product.setStatus(1);

        when(cartItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Arrays.asList(item));
        sku.setStatus(1);
        when(skuMapper.selectBatchIds(anyCollection())).thenReturn(java.util.List.of(sku));
        when(productMapper.selectBatchIds(anyCollection())).thenReturn(java.util.List.of(product));
        when(promotionRuleMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        // Act
        CartListVO result = cartService.getCartList(testUserId);

        // Assert
        assertNotNull(result);
        assertFalse(result.getItems().isEmpty());
        assertEquals(1, result.getItems().size());
        assertEquals(new BigDecimal("59.80"), result.getTotalAmount()); // 29.90 * 2
    }

    /**
     * 测试获取购物车列表 - 满减优惠
     */
    @Test
    void getCartList_shouldApplyDiscount_whenTotalAmountMeetsThreshold() {
        // Arrange
        CartItem item = new CartItem();
        item.setId(1L);
        item.setUserId(testUserId);
        item.setProductId(testProductId);
        item.setSkuId(testSkuId);
        item.setQuantity(5);
        item.setSelected(1);

        ProductSku sku = new ProductSku();
        sku.setId(testSkuId);
        sku.setProductId(testProductId);
        sku.setPrice(new BigDecimal("20.00"));
        sku.setSpecName("500g");
        sku.setStock(100);

        Product product = new Product();
        product.setId(testProductId);
        product.setName("测试商品");
        product.setMainImage("http://example.com/image.jpg");
        product.setStatus(1);

        PromotionRule rule = new PromotionRule();
        rule.setId(1L);
        rule.setName("满100减10");
        rule.setMinAmount(new BigDecimal("100"));
        rule.setDiscount(new BigDecimal("10"));
        rule.setStatus(1);

        when(cartItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Arrays.asList(item));
        sku.setStatus(1);
        when(skuMapper.selectBatchIds(anyCollection())).thenReturn(java.util.List.of(sku));
        when(productMapper.selectBatchIds(anyCollection())).thenReturn(java.util.List.of(product));
        when(promotionRuleMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Arrays.asList(rule));

        // Act
        CartListVO result = cartService.getCartList(testUserId);

        // Assert
        assertNotNull(result);
        assertEquals(new BigDecimal("100.00"), result.getTotalAmount()); // 20 * 5
        assertEquals(0, new BigDecimal("10.00").compareTo(result.getDiscountAmount()));
        assertEquals("满100减10", result.getPromotionTip());
    }

    @Test
    void changingQuantityRejectsDisabledSku() {
        CartItem item = new CartItem();
        item.setUserId(testUserId);
        item.setProductId(testProductId);
        item.setSkuId(testSkuId);
        ProductSku sku = new ProductSku();
        sku.setStatus(0);
        sku.setStock(5);
        sku.setProductId(testProductId);
        Product product = new Product();
        product.setId(testProductId);
        product.setStatus(1);
        when(cartItemMapper.selectById(1L)).thenReturn(item);
        when(skuMapper.selectById(testSkuId)).thenReturn(sku);
        when(productMapper.selectById(testProductId)).thenReturn(product);
        var error = assertThrows(BizException.class, () -> cartService.updateQuantity(testUserId, 1L, 2));
        assertEquals(ResultCode.PRODUCT_OFF_SHELF, error.getResultCode());
        verify(cartItemMapper, never()).updateById(any(CartItem.class));
    }

    @Test
    void addingMoreThanStockThrowsToRollBackIncrement() {
        CartAddDto dto = new CartAddDto();
        dto.setSkuId(testSkuId);
        dto.setQuantity(2);
        ProductSku sku = new ProductSku();
        sku.setStock(2);
        sku.setStatus(1);
        sku.setProductId(testProductId);
        Product product = new Product();
        product.setStatus(1);
        when(productMapper.selectById(testProductId)).thenReturn(product);
        when(skuMapper.selectById(testSkuId)).thenReturn(sku);
        when(cartItemMapper.lockedQuantity(testUserId, testSkuId)).thenReturn(3);

        BizException exception = assertThrows(BizException.class, () -> cartService.addToCart(testUserId,dto));
        assertEquals(ResultCode.STOCK_NOT_ENOUGH, exception.getResultCode());
        verify(cartItemMapper).increment(testUserId, testProductId, testSkuId, 2);
    }
}
