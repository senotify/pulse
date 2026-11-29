package com.senotify.pulse.post;

import com.senotify.pulse.common.ApiException;
import com.senotify.pulse.common.CursorPage;
import com.senotify.pulse.common.outbox.OutboxWriter;
import com.senotify.pulse.common.PageParams;
import com.senotify.pulse.identity.UserRepository;
import com.senotify.pulse.post.PostRepository.Counter;
import com.senotify.pulse.post.PostRepository.PostCore;
import com.senotify.pulse.post.PostRepository.PostRow;
import com.senotify.pulse.social.SocialRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PostService {

    private final PostRepository posts;
    private final UserRepository users;
    private final SocialRepository graph;
    private final OutboxWriter outbox;
    private final MediaRepository media;
    private final MeterRegistry meters;

    PostService(PostRepository posts, UserRepository users, SocialRepository graph, OutboxWriter outbox,
                MediaRepository media, MeterRegistry meters) {
        this.posts = posts;
        this.users = users;
        this.graph = graph;
        this.outbox = outbox;
        this.media = media;
        this.meters = meters;
    }

    static final int MAX_MEDIA = 4;

    /** Text is optional when photos are attached, as on X. Media ids must be the viewer's own unposted uploads. */
    @Transactional
    PostView create(long viewer, String content, Long replyToId, List<Long> mediaIds) {
        String text = content == null ? "" : content.strip();
        List<Long> attachments = mediaIds == null ? List.of() : mediaIds.stream().distinct().toList();
        if (text.isEmpty() && attachments.isEmpty()) {
            throw ApiException.badRequest("Post cannot be blank");
        }
        if (attachments.size() > MAX_MEDIA) {
            throw ApiException.badRequest("A post can have at most " + MAX_MEDIA + " photos");
        }
        Long parentId = null;
        if (replyToId != null) {
            PostCore parent = original(existing(replyToId));
            requireNotBlocked(viewer, parent.authorId(), "You cannot reply to this post");
            parentId = parent.id();
        }
        long id = posts.insert(viewer, text, parentId, null);
        if (media.claim(viewer, id, attachments) != attachments.size()) {
            // Rolls back the whole post: someone else's upload, an already used one, or an expired one.
            throw ApiException.badRequest("Some photos are no longer available; upload them again");
        }
        if (parentId != null) {
            posts.adjust(parentId, Counter.REPLIES, 1);
        }
        var payload = new HashMap<String, Object>();
        payload.put("postId", id);
        payload.put("authorId", viewer);
        payload.put("replyToId", parentId);
        outbox.append("post", id, "PostCreated", payload);
        meters.counter("pulse.posts.created", "kind", parentId == null ? "post" : "reply").increment();
        return get(id, viewer);
    }

    @Transactional(readOnly = true)
    public PostView get(long id, long viewer) {
        return hydrate(posts.findRows(List.of(id), viewer), viewer).stream()
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("Post not found"));
    }

    @Transactional
    void delete(long viewer, long id) {
        PostCore post = existing(id);
        if (post.authorId() != viewer) {
            throw ApiException.forbidden("You can only delete your own posts");
        }
        if (post.replyToId() != null) {
            posts.adjust(post.replyToId(), Counter.REPLIES, -1);
        }
        if (post.repostOfId() != null) {
            posts.adjust(post.repostOfId(), Counter.REPOSTS, -1);
        }
        posts.delete(id);
        outbox.append("post", id, "PostDeleted", Map.of("postId", id, "authorId", viewer));
    }

    /** Liking a repost likes the original, as the original is what the viewer is reacting to. */
    @Transactional
    PostView like(long viewer, long id) {
        PostCore target = original(existing(id));
        requireNotBlocked(viewer, target.authorId(), "You cannot like this post");
        if (posts.like(viewer, target.id())) {
            posts.adjust(target.id(), Counter.LIKES, 1);
            outbox.append("post", target.id(), "PostLiked", Map.of("postId", target.id(), "userId", viewer));
        }
        return get(target.id(), viewer);
    }

    @Transactional
    PostView unlike(long viewer, long id) {
        PostCore target = original(existing(id));
        if (posts.unlike(viewer, target.id())) {
            posts.adjust(target.id(), Counter.LIKES, -1);
            outbox.append("post", target.id(), "PostUnliked", Map.of("postId", target.id(), "userId", viewer));
        }
        return get(target.id(), viewer);
    }

    /** Idempotent: reposting twice returns the existing repost. */
    @Transactional
    PostView repost(long viewer, long id) {
        PostCore target = original(existing(id));
        requireNotBlocked(viewer, target.authorId(), "You cannot repost this post");
        long repostId = posts.findRepostId(viewer, target.id()).orElseGet(() -> {
            long created = posts.insert(viewer, null, null, target.id());
            posts.adjust(target.id(), Counter.REPOSTS, 1);
            outbox.append("post", created, "PostReposted",
                    Map.of("postId", created, "originalId", target.id(), "userId", viewer));
            return created;
        });
        return get(repostId, viewer);
    }

    @Transactional
    PostView unrepost(long viewer, long id) {
        PostCore target = original(existing(id));
        posts.findRepostId(viewer, target.id()).ifPresent(repostId -> {
            posts.delete(repostId);
            posts.adjust(target.id(), Counter.REPOSTS, -1);
            outbox.append("post", repostId, "PostDeleted", Map.of("postId", repostId, "authorId", viewer));
        });
        return get(target.id(), viewer);
    }

    @Transactional(readOnly = true)
    CursorPage<PostView> byAuthor(String username, long viewer, PostRepository.AuthorFilter filter, PageParams page) {
        long author = users.findIdByUsername(username).orElseThrow(() -> ApiException.notFound("User not found"));
        List<PostRow> rows = posts.byAuthor(author, viewer, filter, page.cursor(), page.fetchSize());
        return page(rows, viewer, page);
    }

    /** The posts a user liked, most recently liked first. Likes are public, like follows. */
    @Transactional(readOnly = true)
    CursorPage<PostView> likedBy(String username, long viewer, String cursor, Integer limit) {
        long user = users.findIdByUsername(username).orElseThrow(() -> ApiException.notFound("User not found"));
        int size = PageParams.of(null, limit).limit();
        List<PostRepository.LikeRef> refs = posts.likedBy(user, viewer, PostRepository.LikeCursor.parse(cursor), size + 1);
        boolean more = refs.size() > size;
        List<PostRepository.LikeRef> pageRefs = more ? refs.subList(0, size) : refs;
        List<PostView> items = render(pageRefs.stream().map(PostRepository.LikeRef::postId).toList(), viewer);
        return new CursorPage<>(items, more ? PostRepository.LikeCursor.encode(pageRefs.getLast()) : null);
    }

    @Transactional(readOnly = true)
    CursorPage<PostView> replies(long postId, long viewer, PageParams page) {
        PostView parent = get(postId, viewer); // 404s for missing or hidden posts
        List<PostRow> rows = posts.replies(parent.id(), viewer, page.cursor(), page.fetchSize());
        return page(rows, viewer, page);
    }

    /**
     * The conversation above a reply, root first. Posts the viewer may not see are skipped, so the
     * chain can have gaps, like any thread with deleted or blocked participants.
     */
    @Transactional(readOnly = true)
    List<PostView> ancestors(long postId, long viewer) {
        get(postId, viewer); // 404s for missing or hidden posts
        return render(posts.ancestorIds(postId, MAX_THREAD_DEPTH), viewer);
    }

    private static final int MAX_THREAD_DEPTH = 50;

    /**
     * Renders post ids in the given order with the same visibility rules as every other read,
     * silently skipping posts the viewer may not see. The timeline module renders its candidates with it.
     */
    public List<PostView> render(List<Long> ids, long viewer) {
        Map<Long, PostView> byId = hydrate(posts.findRows(ids, viewer), viewer).stream()
                .collect(Collectors.toMap(PostView::id, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /** Paginates on the raw rows, before hydration, so a dropped repost never shifts the cursor. */
    private CursorPage<PostView> page(List<PostRow> rows, long viewer, PageParams page) {
        CursorPage<PostRow> raw = CursorPage.of(rows, page, PostRow::id);
        return new CursorPage<>(hydrate(raw.items(), viewer), raw.nextCursor());
    }

    /** Attaches originals to reposts; drops reposts whose original the viewer may not see. */
    private List<PostView> hydrate(List<PostRow> rows, long viewer) {
        List<Long> originalIds = rows.stream().map(PostRow::repostOfId).filter(Objects::nonNull).distinct().toList();
        List<PostRow> originalRows = posts.findRows(originalIds, viewer);

        // One query for the photos of every post on the page, originals included.
        List<Long> allIds = new java.util.ArrayList<>(rows.stream().map(PostRow::id).toList());
        originalRows.forEach(row -> allIds.add(row.id()));
        Map<Long, List<MediaView>> photos = media.forPosts(allIds);

        Map<Long, PostView> originals = originalRows.stream()
                .collect(Collectors.toMap(PostRow::id,
                        row -> row.toView(null).withMedia(photos.getOrDefault(row.id(), List.of()), null)));
        return rows.stream()
                .filter(row -> row.repostOfId() == null || originals.containsKey(row.repostOfId()))
                .map(row -> {
                    PostView original = row.repostOfId() == null ? null : originals.get(row.repostOfId());
                    return row.toView(original).withMedia(photos.getOrDefault(row.id(), List.of()), original);
                })
                .toList();
    }

    private PostCore existing(long id) {
        return posts.findCore(id).orElseThrow(() -> ApiException.notFound("Post not found"));
    }

    private PostCore original(PostCore post) {
        return post.repostOfId() == null ? post : existing(post.repostOfId());
    }

    private void requireNotBlocked(long viewer, long author, String message) {
        if (graph.isBlockedEitherWay(viewer, author)) {
            throw ApiException.forbidden(message);
        }
    }
}
