package org.adnan.travner.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.entry.*;
import org.adnan.travner.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * Data seeder to populate the database with sample data for development and testing
 */
@Component
@Profile("!prod & !test")
@RequiredArgsConstructor
@Slf4j
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PostRepository postRepository;
    private final ChatConversationRepository chatConversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final CommentRepository commentRepository;
    private final ItineraryRepository itineraryRepository;
    private final LocalGuideRepository localGuideRepository;
    private final TravelBuddyRepository travelBuddyRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) throws Exception {
        // Only seed data if MongoDB is available and no users exist
        if (isMongoDbAvailable() && userRepository.count() == 0) {
            log.info("Starting data seeding...");
            seedUsers();
            seedPosts();
            seedChatConversations();
            seedItineraries();
            seedLocalGuides();
            seedTravelBuddies();
            log.info("Data seeding completed successfully!");
        } else if (userRepository.count() > 0) {
            log.info("Database already contains data. Skipping seeding.");
        } else {
            log.warn("MongoDB not available. Skipping data seeding.");
        }
    }

    private boolean isMongoDbAvailable() {
        try {
            userRepository.count();
            return true;
        } catch (Exception e) {
            log.debug("MongoDB not available: {}", e.getMessage());
            return false;
        }
    }

    private void seedUsers() {
        log.info("Seeding users...");
        
        List<UserEntry> users = Arrays.asList(
            UserEntry.builder()
                .userName("john_doe")
                .password(passwordEncoder.encode("password123"))
                .email("john.doe@example.com")
                .firstName("John")
                .lastName("Doe")
                .bio("Weekend trips out of Dhaka, mostly by train")
                .location("Dhaka")
                .roles(Arrays.asList("USER"))
                .active(true)
                .createdAt(LocalDateTime.now().minusDays(30))
                .build(),
                
            UserEntry.builder()
                .userName("jane_smith")
                .password(passwordEncoder.encode("password123"))
                .email("jane.smith@example.com")
                .firstName("Jane")
                .lastName("Smith")
                .bio("Photographs rivers and boats; slow travel by launch")
                .location("Khulna")
                .roles(Arrays.asList("USER"))
                .active(true)
                .createdAt(LocalDateTime.now().minusDays(25))
                .build(),
                
            UserEntry.builder()
                .userName("mike_wilson")
                .password(passwordEncoder.encode("password123"))
                .email("mike.wilson@example.com")
                .firstName("Mike")
                .lastName("Wilson")
                .bio("Hill tracts on a budget: Bandarban, Sajek, Rangamati")
                .location("Chattogram")
                .roles(Arrays.asList("USER"))
                .active(true)
                .createdAt(LocalDateTime.now().minusDays(20))
                .build(),
                
            UserEntry.builder()
                .userName("sarah_jones")
                .password(passwordEncoder.encode("password123"))
                .email("sarah.jones@example.com")
                .firstName("Sarah")
                .lastName("Jones")
                .bio("Tea estates, haor season and the rest of Sylhet division")
                .location("Sylhet")
                .roles(Arrays.asList("USER"))
                .active(true)
                .createdAt(LocalDateTime.now().minusDays(15))
                .build(),
                
            UserEntry.builder()
                .userName("alex_chen")
                .password(passwordEncoder.encode("password123"))
                .email("alex.chen@example.com")
                .firstName("Alex")
                .lastName("Chen")
                .bio("Eats my way around Old Dhaka and writes it down")
                .location("Old Dhaka")
                .roles(Arrays.asList("USER"))
                .active(true)
                .createdAt(LocalDateTime.now().minusDays(10))
                .build()
        );
        
        userRepository.saveAll(users);
        log.info("Seeded {} users", users.size());
    }

    private void seedPosts() {
        log.info("Seeding posts...");
        
        List<UserEntry> users = userRepository.findAll();
        if (users.isEmpty()) {
            log.warn("No users found. Cannot seed posts.");
            return;
        }
        
        List<PostEntry> posts = Arrays.asList(
            PostEntry.builder()
                .title("Sunrise over the fishing boats at Cox's Bazar")
                .content("Got to Laboni Point before six and had the beach almost to myself. The painted boats come in with the tide around 7, and the fish market behind them opens right after. Worth the early alarm.")
                .location("Cox's Bazar, Chattogram")
                .author(users.get(0))
                .tags(Arrays.asList("coxs-bazar", "beach", "sunrise", "photography"))
                .upvotes(15)
                .downvotes(1)
                .published(true)
                .createdAt(LocalDateTime.now().minusDays(5))
                .build(),
                
            PostEntry.builder()
                .title("Two days in the Sundarbans by launch")
                .content("Booked a two-night launch from Khulna. We saw spotted deer at Kotka and heard (never saw) a tiger near Kochikhali. Bring mosquito repellent and a power bank, there is no charging after dark.")
                .location("Sundarbans, Khulna")
                .author(users.get(1))
                .tags(Arrays.asList("sundarbans", "mangrove", "wildlife", "boat-trip"))
                .upvotes(23)
                .downvotes(0)
                .published(true)
                .createdAt(LocalDateTime.now().minusDays(3))
                .build(),
                
            PostEntry.builder()
                .title("Tea garden walk in Sreemangal on a budget")
                .content("Stayed at a guesthouse for 1,200 BDT a night and walked the Lawachara trail in the morning. Seven-layer tea at Nilkantha is a must. The whole weekend cost under 5,000 BDT including the train from Dhaka.")
                .location("Sreemangal, Sylhet")
                .author(users.get(2))
                .tags(Arrays.asList("sylhet", "tea-garden", "budget-travel", "trekking"))
                .upvotes(45)
                .downvotes(2)
                .published(true)
                .createdAt(LocalDateTime.now().minusDays(1))
                .build(),
                
            PostEntry.builder()
                .title("Clouds at Nilgiri, Bandarban")
                .content("Took the jeep from Bandarban town at dawn and reached Nilgiri above the clouds. Plan for the army checkpoint and carry your NID. The road is rough after rain, so go in winter if you can.")
                .location("Bandarban, Chattogram")
                .author(users.get(3))
                .tags(Arrays.asList("bandarban", "hills", "clouds", "road-trip"))
                .upvotes(12)
                .downvotes(0)
                .published(true)
                .createdAt(LocalDateTime.now().minusHours(6))
                .build(),
                
            PostEntry.builder()
                .title("Old Dhaka food walk: Nazira Bazar to Chawkbazar")
                .content("Started with haji biryani at noon, then bakarkhani, lassi at Beauty and kebabs in the evening. Go on a weekday afternoon and take a rickshaw between stops, the lanes are too tight for anything else.")
                .location("Old Dhaka, Dhaka")
                .author(users.get(4))
                .tags(Arrays.asList("dhaka", "food", "street-food", "old-dhaka"))
                .upvotes(18)
                .downvotes(1)
                .published(true)
                .createdAt(LocalDateTime.now().minusHours(2))
                .build()
        );
        
        postRepository.saveAll(posts);
        log.info("Seeded {} posts", posts.size());
    }

    private void seedChatConversations() {
        log.info("Seeding chat conversations...");
        
        List<UserEntry> users = userRepository.findAll();
        if (users.size() < 2) {
            log.warn("Not enough users to create conversations.");
            return;
        }
        
        // Create a group conversation
        ChatConversation groupConversation = ChatConversation.builder()
            .title("Sylhet trip planning")
            .type("GROUP")
            .participantIds(Arrays.asList(users.get(0).getId().toString(), users.get(1).getId().toString(), users.get(2).getId().toString()))
            .createdAt(LocalDateTime.now().minusDays(10))
            .build();
        
        chatConversationRepository.save(groupConversation);
        
        // Create direct conversations
        ChatConversation directConversation1 = ChatConversation.builder()
            .title("Direct Message")
            .type("DIRECT")
            .participantIds(Arrays.asList(users.get(0).getId().toString(), users.get(1).getId().toString()))
            .createdAt(LocalDateTime.now().minusDays(5))
            .build();
        
        ChatConversation directConversation2 = ChatConversation.builder()
            .title("Direct Message")
            .type("DIRECT")
            .participantIds(Arrays.asList(users.get(1).getId().toString(), users.get(2).getId().toString()))
            .createdAt(LocalDateTime.now().minusDays(3))
            .build();
        
        chatConversationRepository.saveAll(Arrays.asList(directConversation1, directConversation2));
        
        // Add some sample messages
        seedChatMessages(groupConversation, users);
        seedChatMessages(directConversation1, Arrays.asList(users.get(0), users.get(1)));
        
        log.info("Seeded chat conversations and messages");
    }

    private void seedChatMessages(ChatConversation conversation, List<UserEntry> participants) {
        List<ChatMessage> messages = Arrays.asList(
            ChatMessage.builder()
                .conversationId(conversation.getId().toString())
                .senderId(participants.get(0).getId().toString())
                .senderUsername(participants.get(0).getUserName())
                .content("Is anyone taking the Parabat Express to Sreemangal on the 15th?")
                .messageType("TEXT")
                .createdAt(LocalDateTime.now().minusDays(2))
                .build(),
                
            ChatMessage.builder()
                .conversationId(conversation.getId().toString())
                .senderId(participants.get(1).getId().toString())
                .senderUsername(participants.get(1).getUserName())
                .content("Yes, booked snigdha seats. Leaving Kamalapur at 6:40.")
                .messageType("TEXT")
                .createdAt(LocalDateTime.now().minusDays(1))
                .build(),
                
            ChatMessage.builder()
                .conversationId(conversation.getId().toString())
                .senderId(participants.get(0).getId().toString())
                .senderUsername(participants.get(0).getUserName())
                .content("Good. Lawachara is best early, so plan the forest walk for the second morning.")
                .messageType("TEXT")
                .createdAt(LocalDateTime.now().minusHours(12))
                .build()
        );
        
        chatMessageRepository.saveAll(messages);
    }

    private void seedItineraries() {
        log.info("Seeding itineraries...");

        List<UserEntry> users = userRepository.findAll();
        if (users.size() < 4) {
            log.warn("Not enough users. Cannot seed itineraries.");
            return;
        }

        LocalDateTime sylhetStart = LocalDateTime.now().plusDays(20).withHour(0).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime sundarbansStart = LocalDateTime.now().plusDays(40).withHour(0).withMinute(0).withSecond(0).withNano(0);

        List<ItineraryEntry> itineraries = Arrays.asList(
            ItineraryEntry.builder()
                .title("Sreemangal tea country in 3 days")
                .description("Train from Dhaka, two nights near Lawachara, tea estates by rickshaw and seven-layer tea before heading back.")
                .destination("Sreemangal")
                .destinationCountry("Bangladesh")
                .destinationCity("Sreemangal")
                .startDate(sylhetStart)
                .endDate(sylhetStart.plusDays(2).withHour(23))
                .estimatedBudget(9500)
                .currency("BDT")
                .author(users.get(3))
                .tags(Arrays.asList("tea", "forest", "train"))
                .items(Arrays.asList(
                    item("Parabat Express to Sreemangal", "Kamalapur station", "transport", sylhetStart.withHour(6).withMinute(40), sylhetStart.withHour(11).withMinute(30), 500, "Book snigdha class a week ahead"),
                    item("Check in near Lawachara", "Radhanagar", "accommodation", sylhetStart.withHour(13), sylhetStart.withHour(14), 3500, null),
                    item("Lawachara forest walk", "Lawachara National Park", "activity", sylhetStart.plusDays(1).withHour(7), sylhetStart.plusDays(1).withHour(10), 300, "Go early to hear the hoolock gibbons"),
                    item("Seven-layer tea at Nilkantha", "Ramnagar", "food", sylhetStart.plusDays(1).withHour(16), sylhetStart.plusDays(1).withHour(17), 100, null),
                    item("Train back to Dhaka", "Sreemangal station", "transport", sylhetStart.plusDays(2).withHour(15), sylhetStart.plusDays(2).withHour(20), 500, null)))
                .isPublic(true)
                .isTemplate(true)
                .createdAt(LocalDateTime.now().minusDays(5))
                .build(),

            ItineraryEntry.builder()
                .title("Sundarbans by launch, 3 days")
                .description("Leave from Mongla with a licensed tour operator: Karamjal, Kotka beach and the creeks at dawn.")
                .destination("Sundarbans")
                .destinationCountry("Bangladesh")
                .destinationCity("Mongla")
                .startDate(sundarbansStart)
                .endDate(sundarbansStart.plusDays(2).withHour(23))
                .estimatedBudget(18000)
                .currency("BDT")
                .author(users.get(1))
                .tags(Arrays.asList("mangrove", "river", "wildlife"))
                .items(Arrays.asList(
                    item("Board the launch at Mongla", "Mongla ghat", "transport", sundarbansStart.withHour(8), sundarbansStart.withHour(9), 15000, "Package includes meals and forest permits"),
                    item("Karamjal wildlife centre", "Karamjal", "sightseeing", sundarbansStart.withHour(11), sundarbansStart.withHour(13), 0, null),
                    item("Dawn boat ride in the creeks", "Kotka", "activity", sundarbansStart.plusDays(1).withHour(5).withMinute(30), sundarbansStart.plusDays(1).withHour(8), 0, "Keep quiet; deer and kingfishers come to the banks"),
                    item("Kotka beach walk", "Kotka", "activity", sundarbansStart.plusDays(1).withHour(15), sundarbansStart.plusDays(1).withHour(17), 0, null)))
                .isPublic(true)
                .createdAt(LocalDateTime.now().minusDays(3))
                .build()
        );

        itineraryRepository.saveAll(itineraries);
        log.info("Seeded {} itineraries", itineraries.size());
    }

    private static ItineraryEntry.ItineraryItem item(String title, String location, String category,
                                                     LocalDateTime start, LocalDateTime end, int cost, String notes) {
        return ItineraryEntry.ItineraryItem.builder()
            .title(title)
            .location(location)
            .category(category)
            .startTime(start)
            .endTime(end)
            .estimatedCost(cost)
            .currency("BDT")
            .notes(notes)
            .build();
    }

    private void seedLocalGuides() {
        log.info("Seeding local guides...");

        List<UserEntry> users = userRepository.findAll();
        if (users.size() < 5) {
            log.warn("Not enough users. Cannot seed local guides.");
            return;
        }

        List<LocalGuideEntry> guides = Arrays.asList(
            LocalGuideEntry.builder()
                .user(users.get(4))
                .location("Old Dhaka, Dhaka")
                .city("Dhaka")
                .country("Bangladesh")
                .bio("Evening food walks from Nazira Bazar to Chawkbazar: biryani, bakarkhani, lassi and kebabs.")
                .specialties(Arrays.asList("food", "history", "markets"))
                .languages(Arrays.asList("Bangla", "English"))
                .hourlyRate(java.math.BigDecimal.valueOf(800))
                .currency("BDT")
                .isAvailable(true)
                .contactMethod("chat")
                .createdAt(LocalDateTime.now().minusDays(2))
                .build(),

            LocalGuideEntry.builder()
                .user(users.get(3))
                .location("Sreemangal, Sylhet")
                .city("Sreemangal")
                .country("Bangladesh")
                .bio("Tea estate and Lawachara forest walks, with tips on where to stay and eat.")
                .specialties(Arrays.asList("nature", "tea", "birding"))
                .languages(Arrays.asList("Bangla", "English", "Sylheti"))
                .hourlyRate(java.math.BigDecimal.valueOf(600))
                .currency("BDT")
                .isAvailable(true)
                .contactMethod("chat")
                .createdAt(LocalDateTime.now().minusDays(1))
                .build()
        );

        localGuideRepository.saveAll(guides);
        log.info("Seeded {} local guides", guides.size());
    }

    private void seedTravelBuddies() {
        log.info("Seeding travel buddies...");

        List<UserEntry> users = userRepository.findAll();
        if (users.size() < 3) {
            log.warn("Not enough users. Cannot seed travel buddies.");
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        List<TravelBuddyEntry> buddies = Arrays.asList(
            TravelBuddyEntry.builder()
                .requester(users.get(2))
                .destination("Sajek Valley, Rangamati")
                .destinationCountry("Bangladesh")
                .destinationCity("Sajek")
                .travelDate(now.plusDays(30))
                .returnDate(now.plusDays(32))
                .description("Overnight bus to Khagrachari, jeep to Sajek, sunrise at Konglak. Looking for two or three people to share the jeep.")
                .travelPurpose("adventure")
                .status(TravelBuddyEntry.BuddyStatus.ACTIVE)
                .interests(Arrays.asList("hills", "sunrise", "hiking"))
                .budgetRange("BDT 6,000-8,000")
                .createdAt(now.minusDays(1))
                .expiresAt(now.plusDays(29))
                .build(),

            TravelBuddyEntry.builder()
                .requester(users.get(0))
                .destination("Saint Martin's Island")
                .destinationCountry("Bangladesh")
                .destinationCity("Saint Martin")
                .travelDate(now.plusDays(45))
                .returnDate(now.plusDays(48))
                .description("Bus to Teknaf, ship to the island, one night at Chera Dwip. Happy to split a cottage.")
                .travelPurpose("leisure")
                .status(TravelBuddyEntry.BuddyStatus.ACTIVE)
                .interests(Arrays.asList("beach", "seafood", "snorkelling"))
                .budgetRange("BDT 10,000-14,000")
                .createdAt(now.minusHours(6))
                .expiresAt(now.plusDays(44))
                .build()
        );

        travelBuddyRepository.saveAll(buddies);
        log.info("Seeded {} travel buddies", buddies.size());
    }
}