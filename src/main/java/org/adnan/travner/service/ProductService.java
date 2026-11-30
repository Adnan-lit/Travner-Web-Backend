package org.adnan.travner.service;

import org.adnan.travner.util.SearchText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.ProductDTO;
import org.adnan.travner.dto.ProductRequest;
import org.adnan.travner.entry.MediaEntry;
import org.adnan.travner.entry.ProductEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.exception.ForbiddenException;
import org.adnan.travner.exception.ResourceNotFoundException;
import org.adnan.travner.repository.MediaRepository;
import org.adnan.travner.repository.ProductRepository;
import org.adnan.travner.repository.UserRepository;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final MediaRepository mediaRepository;

    /**
     * Get all available products with pagination
     */
    public Page<ProductDTO> getAllAvailableProducts(Pageable pageable) {
        Page<ProductEntry> products = productRepository.findByIsAvailableTrue(pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Get product by ID
     */
    public Optional<ProductDTO> getProductById(String id) {
        Optional<ProductEntry> product = productRepository.findById(new org.bson.types.ObjectId(id));
        return product.map(this::convertToDTO);
    }

    /**
     * Search products by query
     */
    public Page<ProductDTO> searchProducts(String query, Pageable pageable) {
        Page<ProductEntry> products = productRepository.searchProducts(SearchText.literal(query), pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Get products by category
     */
    public Page<ProductDTO> getProductsByCategory(String category, Pageable pageable) {
        Page<ProductEntry> products = productRepository.findByCategoryAndIsAvailableTrue(category, pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Get products by location
     */
    public Page<ProductDTO> getProductsByLocation(String location, Pageable pageable) {
        Page<ProductEntry> products = productRepository.findByLocationContainingIgnoreCaseAndIsAvailableTrue(location,
                pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Get products by tags
     */
    public Page<ProductDTO> getProductsByTags(List<String> tags, Pageable pageable) {
        Page<ProductEntry> products = productRepository.findByTagsInAndIsAvailableTrue(tags, pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Get products by seller
     */
    public Page<ProductDTO> getProductsBySeller(String sellerId, Pageable pageable) {
        Page<ProductEntry> products = productRepository.findBySellerIdAndIsAvailableTrue(sellerId, pageable);
        return products.map(this::convertToDTO);
    }

    /**
     * Create a new product (Admin only)
     */
    @Transactional
    public ProductDTO createProduct(String username, ProductRequest request) {
        // Get user information
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new RuntimeException("User not found: " + username);
        }
        
        // Check if user has admin role
        if (user.getRoles() == null || !user.getRoles().contains("ADMIN")) {
            throw new RuntimeException("Only administrators can create products");
        }

        ProductEntry product = new ProductEntry();
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());
        product.setCategory(request.getCategory());
        
        // Initialize images list
        List<String> images = new ArrayList<>();
        
        // Add existing image URLs if provided
        if (request.getImages() != null) {
            images.addAll(request.getImages());
        }
        
        product.setImages(images);
        product.setSellerId(user.getId().toString());
        product.setSellerUsername(user.getUserName());
        product.setStockQuantity(request.getStockQuantity());
        product.setIsAvailable(true);
        product.setLocation(request.getLocation());
        product.setTags(request.getTags());
        product.setCreatedAt(LocalDateTime.now());
        product.setUpdatedAt(LocalDateTime.now());
        product.setViews(0);
        product.setRating(0.0);
        product.setReviewCount(0);

        ProductEntry savedProduct = productRepository.save(product);

        // Associate media with the product if media IDs are provided
        if (request.getMediaIds() != null && !request.getMediaIds().isEmpty()) {
            List<String> mediaUrls = associateMediaWithProduct(request.getMediaIds(), savedProduct.getId(), user);
            // Add each media URL at most once (P2-04).
            for (String mediaUrl : mediaUrls) {
                if (!images.contains(mediaUrl)) {
                    images.add(mediaUrl);
                }
            }
            savedProduct.setImages(images);
            savedProduct = productRepository.save(savedProduct);
        }

        log.info("Product created successfully: {} by user: {}", savedProduct.getId(), username);

        return convertToDTO(savedProduct);
    }

    /**
     * Update an existing product (Admin only)
     */
    @Transactional
    public ProductDTO updateProduct(String productId, String username, ProductRequest request) {
        ProductEntry product = productRepository.findById(new org.bson.types.ObjectId(productId))
                .orElseThrow(() -> new RuntimeException("Product not found: " + productId));

        // Check if user is admin
        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new RuntimeException("User not found");
        }
        
        if (user.getRoles() == null || !user.getRoles().contains("ADMIN")) {
            throw new RuntimeException("Only administrators can update products");
        }

        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());
        product.setCategory(request.getCategory());
        
        // Handle images - preserve existing if new ones are null
        List<String> images = product.getImages();
        if (images == null) {
            images = new ArrayList<>();
        }
        
        // Update with new images if provided
        if (request.getImages() != null) {
            images.clear();
            images.addAll(request.getImages());
        }
        
        product.setStockQuantity(request.getStockQuantity());
        product.setLocation(request.getLocation());
        product.setTags(request.getTags());
        product.setUpdatedAt(LocalDateTime.now());

        ProductEntry savedProduct = productRepository.save(product);

        // Associate new media with the product if media IDs are provided
        if (request.getMediaIds() != null && !request.getMediaIds().isEmpty()) {
            List<String> mediaUrls = associateMediaWithProduct(request.getMediaIds(), savedProduct.getId(), user);
            // Add each media URL at most once (P2-04).
            for (String mediaUrl : mediaUrls) {
                if (!images.contains(mediaUrl)) {
                    images.add(mediaUrl);
                }
            }
            savedProduct.setImages(images);
            savedProduct = productRepository.save(savedProduct);
        }

        log.info("Product updated successfully: {} by user: {}", savedProduct.getId(), username);

        return convertToDTO(savedProduct);
    }

    /**
     * Delete a product (Admin only)
     */
    @Transactional
    public void deleteProduct(String productId, String username) {
        ProductEntry product = productRepository.findById(new org.bson.types.ObjectId(productId))
                .orElseThrow(() -> new RuntimeException("Product not found: " + productId));

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new RuntimeException("User not found");
        }

        // Check if user is admin
        boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        if (!isAdmin) {
            throw new RuntimeException("Only administrators can delete products");
        }

        // Soft delete by marking as unavailable
        product.setIsAvailable(false);
        product.setUpdatedAt(LocalDateTime.now());

        productRepository.save(product);
        log.info("Product deleted successfully: {} by user: {} (admin: {})", productId, username, isAdmin);
    }

    /**
     * Object-level authorization for product media mutations. Sellers may manage
     * media on their own products; administrators may manage any product.
     */
    public void assertCanManageProductMedia(String productId, String username) {
        ProductEntry product = productRepository.findById(new ObjectId(productId))
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));

        UserEntry user = userRepository.findByuserName(username);
        if (user == null) {
            throw new ForbiddenException("Access denied");
        }

        boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
        boolean isSeller = (product.getSellerId() != null
                && product.getSellerId().equals(user.getId().toHexString()))
                || username.equals(product.getSellerUsername());
        if (!isAdmin && !isSeller) {
            throw new ForbiddenException("Only the product seller or an administrator can manage product media");
        }
    }

    /**
     * Get total count of products
     */
    public long getProductCount() {
        return productRepository.count();
    }

    /**
     * Get count of available products
     */
    public long getAvailableProductCount() {
        return productRepository.countByIsAvailableTrue();
    }

    /**
     * Associate media with a product and return media URLs
     */
    private List<String> associateMediaWithProduct(List<String> mediaIds, ObjectId productId, UserEntry user) {
        List<String> mediaUrls = new ArrayList<>();

        for (String mediaId : mediaIds) {
            try {
                Optional<MediaEntry> mediaOptional = mediaRepository.findById(new ObjectId(mediaId));
                if (mediaOptional.isPresent()) {
                    MediaEntry media = mediaOptional.get();

                    // uploadedBy stores the uploader's user ID, not the username.
                    boolean isAdmin = user.getRoles() != null && user.getRoles().contains("ADMIN");
                    boolean isOwner = media.getUploadedBy() != null
                            && media.getUploadedBy().equals(user.getId().toHexString());

                    if (isOwner || isAdmin) {
                        String mediaUrl = "/api/media/" + media.getId();
                        if (productId.equals(media.getProductId())) {
                            // Already associated; return the URL once without re-saving.
                            if (!mediaUrls.contains(mediaUrl)) {
                                mediaUrls.add(mediaUrl);
                            }
                            continue;
                        }

                        media.setProductId(productId);
                        media.setEntityId(productId.toHexString());
                        media.setType("product");
                        mediaRepository.save(media);

                        if (!mediaUrls.contains(mediaUrl)) {
                            mediaUrls.add(mediaUrl);
                        }

                        log.info("Associated media {} with product {}", mediaId, productId);
                    } else {
                        log.warn("User {} is not authorized to associate media {} with product {}",
                                user.getUserName(), mediaId, productId);
                    }
                } else {
                    log.warn("Media not found with ID: {}", mediaId);
                }
            } catch (Exception e) {
                log.error("Error associating media {} with product {}: {}", mediaId, productId, e.getMessage());
            }
        }

        return mediaUrls;
    }

    /**
     * Convert ProductEntry to ProductDTO
     */
    private ProductDTO convertToDTO(ProductEntry product) {
        // Handle null or empty images - provide placeholder
        List<String> images = product.getImages();
        if (images == null || images.isEmpty()) {
            images = List.of("https://via.placeholder.com/400x300/CCCCCC/666666?text=No+Media");
        }
        
        return ProductDTO.builder()
                .id(product.getId().toString())
                .name(product.getName())
                .description(product.getDescription())
                .price(product.getPrice())
                .category(product.getCategory())
                .images(images)
                .sellerId(product.getSellerId())
                .sellerUsername(product.getSellerUsername())
                .stockQuantity(product.getStockQuantity())
                .isAvailable(product.getIsAvailable())
                .location(product.getLocation())
                .tags(product.getTags())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .views(product.getViews())
                .rating(product.getRating())
                .reviewCount(product.getReviewCount())
                .build();
    }
}