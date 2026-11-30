package org.adnan.travner.service;

import org.adnan.travner.dto.TravelBuddyDTO;
import org.adnan.travner.dto.TravelBuddyRequest;
import org.adnan.travner.entry.TravelBuddyEntry;
import org.adnan.travner.repository.TravelBuddyRepository;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TravelBuddyServiceTest {

    @Mock
    private TravelBuddyRepository travelBuddyRepository;

    @InjectMocks
    private TravelBuddyService travelBuddyService;

    @Test
    void createStampsCreatedAtAndExpiryFromRequestedDays() {
        when(travelBuddyRepository.save(any(TravelBuddyEntry.class))).thenAnswer(inv -> {
            TravelBuddyEntry saved = inv.getArgument(0);
            saved.setId(new ObjectId());
            return saved;
        });
        TravelBuddyRequest request = TravelBuddyRequest.builder()
                .destination("Sreemangal")
                .travelDate(LocalDateTime.now().plusDays(10))
                .expiryDays(14)
                .build();

        TravelBuddyDTO dto = travelBuddyService.createTravelBuddy(request, new ObjectId());

        assertThat(dto.getCreatedAt()).isCloseTo(LocalDateTime.now(), org.assertj.core.api.Assertions.within(5, ChronoUnit.SECONDS));
        assertThat(ChronoUnit.DAYS.between(dto.getCreatedAt(), dto.getExpiresAt())).isEqualTo(14);
    }
}
