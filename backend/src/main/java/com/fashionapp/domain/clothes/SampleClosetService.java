package com.fashionapp.domain.clothes;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * FR-32 sample closet: 8 fixed pieces (tops 3, bottoms 2, outer 1, shoes 2) a new user can try the app with before
 * photographing their own clothes. Sample pieces are ordinary closet rows marked is_sample, so combo counts (FR-09) and
 * purchase checks (FR-11) use them as they are. Created at most once while they exist; removed together with their
 * wear records.
 */
@Service
@RequiredArgsConstructor
public class SampleClosetService {

    private final SampleClosetWriter writer;
    private final ClothesRepository clothesRepository;
    private final ClothesEmbedder clothesEmbedder;
    private final EventRecorder eventRecorder;

    // The embedding call waits on the AI server, so it runs after the writer's transaction (same reason as register)
    public SampleClosetResponse create(UUID userId) {
        List<Clothes> created = writer.createIfAbsent(userId);
        if (!created.isEmpty()) {
            // FR-11 similarity needs embeddings; a failure only leaves them empty (fillBatch never throws)
            clothesEmbedder.fillBatch(created);
            eventRecorder.record(userId, EventType.SAMPLE_CLOSET_ADDED, Map.of("pieces", created.size()));
        }
        int count = created.isEmpty() ? clothesRepository.findByUser_IdAndSampleTrue(userId).size() : created.size();
        return new SampleClosetResponse(!created.isEmpty(), count, 0);
    }

    public SampleClosetResponse delete(UUID userId) {
        SampleClosetWriter.Removed removed = writer.deleteAll(userId);
        // Rows are already gone; a storage failure only leaves an unreachable file (logged)
        removed.imageKeys().forEach(writer::deleteImage);
        if (removed.pieces() > 0) {
            eventRecorder.record(userId, EventType.SAMPLE_CLOSET_REMOVED,
                    Map.of("pieces", removed.pieces(), "wears", removed.wears()));
        }
        return new SampleClosetResponse(false, 0, removed.pieces());
    }
}
