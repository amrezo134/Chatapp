package com.creatix.chatapp.viewmodel

import com.creatix.chatapp.util.friendlyError

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.data.Message
import com.creatix.chatapp.data.GroupMessage
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.chatIdFor
import com.creatix.chatapp.repository.ChatRepository
import com.creatix.chatapp.repository.PresenceRepository
import com.creatix.chatapp.ui.screens.QUICK_REACTION_EMOJIS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

class ChatViewModel(
    private val repository: ChatRepository = ChatRepository(),
    private val presenceRepository: PresenceRepository = PresenceRepository()
) : ViewModel() {

    /** مستمع رسايل الشات المفتوح — بيتقفل لما نسيب الشات أو التطبيق يروح ورا */
    private var messagesJob: kotlinx.coroutines.Job? = null
    /** مستمع "بيكتب دلوقتي" — نفس الفكرة */
    private var typingJob: kotlinx.coroutines.Job? = null

    /** أي فشل في الإرسال (نت، صلاحيات..) يتسجل بدل ما يقفل التطبيق */
    private val sendErrorHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.e("ChatViewModel", "send failed", e)
    }

    private val _users = MutableStateFlow<List<ChatUser>>(emptyList())
    val users: StateFlow<List<ChatUser>> = _users

    private val _presenceMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val presenceMap: StateFlow<Map<String, Boolean>> = _presenceMap

    /** حالة حساب واحد (متصل/آخر ظهور) — بتتحسب من نبضات الأجهزة، مش من علم قديم */
    fun presenceOf(uid: String): kotlinx.coroutines.flow.Flow<com.creatix.chatapp.repository.PresenceRepository.Presence> =
        presenceRepository.observePresence(uid)

    fun observePresence() {
        viewModelScope.launch {
            try {
                presenceRepository.observeAllPresence().collect { _presenceMap.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private val _myDisplayName = MutableStateFlow(I18n.s(R.string.me))
    val myDisplayName: StateFlow<String> = _myDisplayName

    fun loadMyDisplayName(uid: String) {
        viewModelScope.launch {
            _myDisplayName.value = repository.getCurrentUserName(uid)
        }
    }

    private val _myProfile = MutableStateFlow<ChatUser?>(null)
    val myProfile: StateFlow<ChatUser?> = _myProfile

    fun loadMyProfile(uid: String) {
        viewModelScope.launch {
            _myProfile.value = repository.getCurrentUser(uid)
        }
    }

    /** بيرفع صورة اخترتها من التليفون ويحدّث بيها صورة البروفايل بتاعتي */
    fun updateMyPhoto(context: Context, uid: String, bytes: ByteArray, fileName: String, mimeType: String) {
        viewModelScope.launch {
            try {
                val url = repository.uploadFileToCloudflare(context.applicationContext, bytes, fileName, mimeType)
                repository.updateUserPhoto(uid, url)
                _myProfile.value = _myProfile.value?.copy(photoUrl = url) ?: repository.getCurrentUser(uid)
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_update_profile_photo))
            }
        }
    }

    /** بيحدّث بايو البروفايل بتاعي */
    fun updateMyBio(uid: String, bio: String) {
        viewModelScope.launch {
            try {
                repository.updateUserBio(uid, bio.trim())
                _myProfile.value = _myProfile.value?.copy(bio = bio.trim()) ?: repository.getCurrentUser(uid)
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_update_bio))
            }
        }
    }

    // ---------------------------------------------------------------
    // أكتر 6 إيموجي بيستخدمهم المستخدم (متخزّنة على السيرفر، بتتزامن بين كل أجهزته)
    // ---------------------------------------------------------------

    private val _quickReactionEmojis = MutableStateFlow(QUICK_REACTION_EMOJIS)
    val quickReactionEmojis: StateFlow<List<String>> = _quickReactionEmojis

    private var quickEmojisLoadedFor: String? = null

    /** بتجيب أكتر 6 إيموجي استخدمهم المستخدم من السيرفر (مرة واحدة لكل جلسة) */
    fun loadQuickReactionEmojis(myUid: String) {
        if (quickEmojisLoadedFor == myUid) return
        quickEmojisLoadedFor = myUid
        viewModelScope.launch {
            try {
                _quickReactionEmojis.value = repository.getTopEmojis(myUid, 6, QUICK_REACTION_EMOJIS)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بتسجّل استخدام إيموجي جديد: تحديث فوري محلي (optimistic) + حفظ على السيرفر بالخلفية */
    fun recordEmojiUsage(myUid: String, emoji: String) {
        val current = _quickReactionEmojis.value.toMutableList()
        current.remove(emoji)
        current.add(0, emoji)
        _quickReactionEmojis.value = current.take(6)

        viewModelScope.launch {
            try {
                repository.recordEmojiUsage(myUid, emoji)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages

    private val _groupMessages = MutableStateFlow<List<GroupMessage>>(emptyList())
    val groupMessages: StateFlow<List<GroupMessage>> = _groupMessages

    private val _otherUserTyping = MutableStateFlow(false)
    val otherUserTyping: StateFlow<Boolean> = _otherUserTyping

    private val _groupTypingNames = MutableStateFlow<List<String>>(emptyList())
    val groupTypingNames: StateFlow<List<String>> = _groupTypingNames

    fun loadUsers(currentUid: String) {
        viewModelScope.launch {
            repository.observeUsers(currentUid).collect { _users.value = it }
        }
    }

    /** بتجيب بيانات يوزر معين بالـ uid مباشرة (مستخدمة لما نفتح شات من إشعار) */
    suspend fun fetchUserByUid(uid: String): ChatUser? = repository.getCurrentUser(uid)

    suspend fun fetchCustomGroupById(groupId: String): ChatGroup? = repository.getCustomGroup(groupId)

    // ---------------------------------------------------------------
    // البحث عن مستخدم بالاسم
    // ---------------------------------------------------------------

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    /** قائمة اليوزرز بعد الفلترة بالاسم (لو الكلمة فاضية بترجع كل اليوزرز) */
    val filteredUsers: StateFlow<List<ChatUser>> = combine(_users, _searchQuery) { users, query ->
        if (query.isBlank()) {
            users
        } else {
            val normalizedQuery = query.trim()
            users.filter { user ->
                user.displayName.contains(normalizedQuery, ignoreCase = true) ||
                    user.email.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), emptyList())

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    // ---------------------------------------------------------------
    // عدد الرسائل غير المقروءة + "بيكتب الآن" لكل يوزر في قائمة المحادثات
    // ---------------------------------------------------------------

    private val _unreadCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** uid -> عدد الرسائل اللي ما اتشافتش. لو مفيش قيمة أو القيمة صفر يبقى معندوش رسائل جديدة */
    val unreadCounts: StateFlow<Map<String, Int>> = _unreadCounts

    private val _typingUsers = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** uid -> هل ده بيكتب لي دلوقتي؟ */
    val typingUsers: StateFlow<Map<String, Boolean>> = _typingUsers

    private val observedChatExtras = mutableSetOf<String>()

    /** بتتنادى كل ما قائمة اليوزرز تتحدث؛ بتبدأ مراقبة الرسائل الغير مقروءة والكتابة لكل يوزر جديد بس (مرة واحدة لكل واحد) */
    fun observeChatListExtras(myUid: String, users: List<ChatUser>) {
        users.forEach { user ->
            if (!observedChatExtras.add(user.uid)) return@forEach
            val chatId = chatIdFor(myUid, user.uid)

            viewModelScope.launch {
                try {
                    repository.observeUnreadCount(chatId, myUid).collect { count ->
                        _unreadCounts.value = _unreadCounts.value + (user.uid to count)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            viewModelScope.launch {
                try {
                    repository.observeTyping(chatId, user.uid).collect { isTyping ->
                        _typingUsers.value = _typingUsers.value + (user.uid to isTyping)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun loadMessages(chatId: String, myUid: String, otherUid: String) {
        // من غير ما نقفل المستمع القديم كان كل فتحة شات بتسيب مستمع شغال وراها
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            repository.ensureChatDocument(myUid, otherUid)
            try {
                repository.observeMessages(chatId, myUid).collect { list ->
                    _messages.value = list
                    repository.markMessagesAsSeen(chatId, myUid, list)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بيقفل مستمع الرسايل (لما نسيب الشات أو التطبيق يروح للخلفية) */
    fun stopMessages() {
        messagesJob?.cancel()
        messagesJob = null
    }

    fun sendMessage(
        context: Context,
        senderId: String,
        receiverId: String,
        text: String,
        replyTo: Message? = null,
        replyToSenderName: String = "",
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L
    ) {
        if (text.isBlank() && fileUrl.isBlank()) return
        viewModelScope.launch(sendErrorHandler) {
            repository.sendMessage(
                context.applicationContext,
                senderId,
                receiverId,
                text.trim(),
                replyTo = replyTo,
                replyToSenderName = replyToSenderName,
                forwarded = forwarded,
                fileUrl = fileUrl,
                fileName = fileName,
                fileType = fileType,
                durationMs = durationMs
            )
        }
    }

    /** مرفق في شات خاص / جروب: بيتحفظ على التليفون ويظهر فورًا بعلامة ساعة ويتبعت لوحده لما النت يكون موجود */
    suspend fun queueAttachment(
        context: Context, kind: String, groupId: String, senderId: String, receiverId: String, senderName: String,
        bytes: ByteArray, fileName: String, mimeType: String, fileType: String, durationMs: Long = 0L
    ) = repository.queueAttachment(
        context.applicationContext, kind, groupId, senderId, receiverId, senderName,
        bytes, fileName, mimeType, fileType, durationMs
    )

    /** بترفع بايتات ملف على Cloudflare وترجع رابطه - بتستخدمها الشاشة قبل ما تبعت رسالة فيها مرفق */
    suspend fun uploadFile(context: Context, bytes: ByteArray, fileName: String, mimeType: String): String =
        repository.uploadFileToCloudflare(context.applicationContext, bytes, fileName, mimeType)

    /** إرسال رسالة "مشاركة جهة اتصال" */
    fun sendContactMessage(context: Context, senderId: String, otherUid: String, contactName: String, contactPhone: String) {
        viewModelScope.launch(sendErrorHandler) {
            repository.sendMessage(
                context.applicationContext, senderId, otherUid, text = "",
                contactName = contactName, contactPhone = contactPhone
            )
        }
    }

    /** إرسال رسالة "استطلاع رأي" */
    fun sendPollMessage(context: Context, senderId: String, otherUid: String, question: String, options: List<String>) {
        viewModelScope.launch(sendErrorHandler) {
            repository.sendMessage(
                context.applicationContext, senderId, otherUid, text = "",
                pollQuestion = question, pollOptions = options
            )
        }
    }

    /** إرسال رسالة "مناسبة" */
    fun sendEventMessage(context: Context, senderId: String, otherUid: String, eventTitle: String, eventTimestamp: Long) {
        viewModelScope.launch(sendErrorHandler) {
            repository.sendMessage(
                context.applicationContext, senderId, otherUid, text = "",
                eventTitle = eventTitle, eventTimestamp = eventTimestamp
            )
        }
    }

    // ---------------------------------------------------------------
    // تعديل وحذف الرسائل (شات خاص)
    // ---------------------------------------------------------------

    fun editMessage(chatId: String, messageId: String, newText: String) {
        if (newText.isBlank()) return
        viewModelScope.launch {
            try {
                repository.editMessage(chatId, messageId, newText.trim())
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteMessage(chatId: String, messageId: String) {
        viewModelScope.launch {
            try {
                repository.deleteMessage(chatId, messageId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بيحدد تفاعل إيموجي على رسالة، أو بيشيله لو نفس الإيموجي متحدد قبل كده */
    fun toggleReaction(chatId: String, message: Message, myUid: String, emoji: String, context: android.content.Context? = null) {
        viewModelScope.launch {
            try {
                val newEmoji = if (message.reactions[myUid] == emoji) null else emoji
                repository.setMessageReaction(chatId, message.id, myUid, newEmoji)
                if (newEmoji != null && context != null) repository.notifyReaction(context.applicationContext, myUid, message.senderId, newEmoji)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun observeTyping(chatId: String, otherUid: String) {
        typingJob?.cancel()
        typingJob = viewModelScope.launch {
            try {
                repository.observeTyping(chatId, otherUid).collect { _otherUserTyping.value = it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun stopTyping() {
        typingJob?.cancel()
        typingJob = null
        _otherUserTyping.value = false
    }

    fun setTyping(chatId: String, myUid: String, isTyping: Boolean) {
        repository.setTyping(chatId, myUid, isTyping)
    }

    fun loadGroupMessages() {
        viewModelScope.launch {
            try {
                repository.observeGroupMessages().collect { _groupMessages.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun sendGroupMessage(
        context: Context,
        senderId: String,
        senderName: String,
        text: String,
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L
    ) {
        if (text.isBlank() && fileUrl.isBlank()) return
        viewModelScope.launch(sendErrorHandler) {
            repository.sendGroupMessage(
                context.applicationContext, senderId, senderName, text.trim(),
                forwarded = forwarded,
                fileUrl = fileUrl,
                fileName = fileName,
                fileType = fileType,
                durationMs = durationMs
            )
        }
    }

    // ---------------------------------------------------------------
    // تعديل وحذف رسائل الجروب العام
    // ---------------------------------------------------------------

    fun editGroupMessage(messageId: String, newText: String) {
        if (newText.isBlank()) return
        viewModelScope.launch {
            try {
                repository.editGroupMessage(messageId, newText.trim())
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteGroupMessage(messageId: String) {
        viewModelScope.launch {
            try {
                repository.deleteGroupMessage(messageId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بيحدد تفاعل إيموجي على رسالة في الجروب العام، أو بيشيله لو نفس الإيموجي متحدد قبل كده */
    fun toggleGroupReaction(message: GroupMessage, myUid: String, emoji: String) {
        viewModelScope.launch {
            try {
                val newEmoji = if (message.reactions[myUid] == emoji) null else emoji
                repository.setGroupMessageReaction(message.id, myUid, newEmoji)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun observeGroupTyping(myUid: String) {
        viewModelScope.launch {
            try {
                repository.observeGroupTyping(myUid).collect { _groupTypingNames.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setGroupTyping(myUid: String, myName: String, isTyping: Boolean) {
        repository.setGroupTyping(myUid, myName, isTyping)
    }

    // ---------------------------------------------------------------
    // عدد رسائل الجروب الغير مقروءة
    // ---------------------------------------------------------------

    private val _groupUnreadCount = MutableStateFlow(0)
    val groupUnreadCount: StateFlow<Int> = _groupUnreadCount

    /** بيراقب عدد رسائل الجروب اللي جت من غيري بعد آخر مرة فتحت فيها الجروب */
    fun observeGroupUnreadCount(myUid: String) {
        viewModelScope.launch {
            try {
                combine(
                    repository.observeGroupMessages(),
                    repository.observeGroupLastRead(myUid)
                ) { messages, lastRead ->
                    messages.count { it.senderId != myUid && it.timestamp > lastRead }
                }.collect { _groupUnreadCount.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بتتنادى وقت ما اليوزر يفتح شاشة الجروب عشان نصفّر العداد */
    fun markGroupAsRead(myUid: String) {
        viewModelScope.launch {
            try {
                repository.markGroupAsRead(myUid)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // ---------------------------------------------------------------
    // الجروبات المخصصة (Custom Groups)
    // ---------------------------------------------------------------

    private val _myCustomGroups = MutableStateFlow<List<ChatGroup>>(emptyList())
    val myCustomGroups: StateFlow<List<ChatGroup>> = _myCustomGroups

    private var observingCustomGroups = false

    fun observeMyCustomGroups(myUid: String) {
        if (observingCustomGroups) return
        observingCustomGroups = true
        viewModelScope.launch {
            try {
                repository.observeMyCustomGroups(myUid).collect { _myCustomGroups.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private val _createGroupState = MutableStateFlow<CreateGroupState>(CreateGroupState.Idle)
    val createGroupState: StateFlow<CreateGroupState> = _createGroupState

    /** بتعمل جروب جديد؛ لو نجح بيتغير الـ state لـ Success ومعاه id الجروب عشان ننتقل لشاشته */
    fun createCustomGroup(
        name: String,
        ownerId: String,
        memberIds: List<String>,
        channel: Boolean = false,
        perms: Map<String, String> = emptyMap(),
        disappearMs: Long = 0L
    ) {
        if (name.isBlank()) {
            _createGroupState.value = CreateGroupState.Error(I18n.s(R.string.give_group_name_first))
            return
        }
        if (memberIds.isEmpty()) {
            _createGroupState.value = CreateGroupState.Error(I18n.s(R.string.pick_least_one_member))
            return
        }
        _createGroupState.value = CreateGroupState.Loading
        viewModelScope.launch {
            try {
                val finalName = if (channel && !name.trim().startsWith("")) " " + name.trim() else name.trim()
                val groupId = repository.createCustomGroup(finalName, ownerId, memberIds, perms, disappearMs)
                if (channel) repository.makeChannel(groupId)
                _createGroupState.value = CreateGroupState.Success(groupId)
            } catch (e: Exception) {
                _createGroupState.value = CreateGroupState.Error(friendlyError(e, I18n.s(R.string.something_went_wrong_try_again_4)))
            }
        }
    }

    fun resetCreateGroupState() {
        _createGroupState.value = CreateGroupState.Idle
    }

    private val _customGroupMessages = MutableStateFlow<List<GroupMessage>>(emptyList())
    val customGroupMessages: StateFlow<List<GroupMessage>> = _customGroupMessages

    fun loadCustomGroupMessages(groupId: String) {
        viewModelScope.launch {
            try {
                repository.observeCustomGroupMessages(groupId).collect { _customGroupMessages.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun sendCustomGroupMessage(
        context: Context,
        groupId: String,
        senderId: String,
        senderName: String,
        text: String,
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L
    ) {
        if (text.isBlank() && fileUrl.isBlank()) return
        viewModelScope.launch(sendErrorHandler) {
            repository.sendCustomGroupMessage(
                context.applicationContext, groupId, senderId, senderName, text.trim(),
                forwarded = forwarded,
                fileUrl = fileUrl,
                fileName = fileName,
                fileType = fileType,
                durationMs = durationMs
            )
        }
    }

    // ---------------------------------------------------------------
    // تعديل وحذف رسائل الجروبات المخصصة
    // ---------------------------------------------------------------

    fun editCustomGroupMessage(groupId: String, messageId: String, newText: String) {
        if (newText.isBlank()) return
        viewModelScope.launch {
            try {
                repository.editCustomGroupMessage(groupId, messageId, newText.trim())
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteCustomGroupMessage(groupId: String, messageId: String) {
        viewModelScope.launch {
            try {
                repository.deleteCustomGroupMessage(groupId, messageId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** بيحدد تفاعل إيموجي على رسالة في جروب مخصص، أو بيشيله لو نفس الإيموجي متحدد قبل كده */
    fun toggleCustomGroupReaction(groupId: String, message: GroupMessage, myUid: String, emoji: String) {
        viewModelScope.launch {
            try {
                val newEmoji = if (message.reactions[myUid] == emoji) null else emoji
                repository.setCustomGroupMessageReaction(groupId, message.id, myUid, newEmoji)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private val _customGroupTypingNames = MutableStateFlow<List<String>>(emptyList())
    val customGroupTypingNames: StateFlow<List<String>> = _customGroupTypingNames

    fun observeCustomGroupTyping(groupId: String, myUid: String) {
        viewModelScope.launch {
            try {
                repository.observeCustomGroupTyping(groupId, myUid).collect { _customGroupTypingNames.value = it }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setCustomGroupTyping(groupId: String, myUid: String, myName: String, isTyping: Boolean) {
        repository.setCustomGroupTyping(groupId, myUid, myName, isTyping)
    }

    private val _customGroupUnreadCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** groupId -> عدد الرسائل الغير مقروءة في الجروبات المخصصة، بتستخدم في قائمة المحادثات */
    val customGroupUnreadCounts: StateFlow<Map<String, Int>> = _customGroupUnreadCounts

    private val observedCustomGroupExtras = mutableSetOf<String>()

    /** بتتنادى كل ما قائمة جروباتي تتحدث؛ بتبدأ مراقبة عدد الرسائل الغير مقروءة لكل جروب جديد بس */
    fun observeCustomGroupListExtras(myUid: String, groups: List<ChatGroup>) {
        groups.forEach { group ->
            if (!observedCustomGroupExtras.add(group.id)) return@forEach
            viewModelScope.launch {
                try {
                    combine(
                        repository.observeCustomGroupMessages(group.id),
                        repository.observeCustomGroupLastRead(group.id, myUid)
                    ) { messages, lastRead ->
                        messages.count { it.senderId != myUid && it.timestamp > lastRead }
                    }.collect { count ->
                        _customGroupUnreadCounts.value = _customGroupUnreadCounts.value + (group.id to count)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun markCustomGroupAsRead(groupId: String, myUid: String) {
        viewModelScope.launch {
            try {
                repository.markCustomGroupAsRead(groupId, myUid)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // ---------------------------------------------------------------
    // إدارة الجروب (صفحة معلومات الجروب): الصورة، البايو، الأعضاء، المشرفين
    // ---------------------------------------------------------------

    private val _groupInfoError = MutableStateFlow<String?>(null)
    val groupInfoError: StateFlow<String?> = _groupInfoError

    fun clearGroupInfoError() {
        _groupInfoError.value = null
    }

    /** بيرفع صورة جديدة للجروب ويحدّثها (مشرفين بس، الـ Firestore rules بترفض غير كده) */
    fun updateGroupPhoto(context: Context, groupId: String, bytes: ByteArray, fileName: String, mimeType: String) {
        viewModelScope.launch {
            try {
                val url = repository.uploadFileToCloudflare(context.applicationContext, bytes, fileName, mimeType)
                repository.updateCustomGroupPhoto(groupId, url)
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_update_group_photo))
            }
        }
    }

    /** بيغيّر اسم الجروب (حسب إذن تعديل الإعدادات) */
    fun renameGroup(groupId: String, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try { repository.updateCustomGroupName(groupId, name) }
            catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_change_group_name)) }
        }
    }

    /** بيحدّث بايو الجروب (مشرفين بس) */
    fun updateGroupBio(groupId: String, bio: String) {
        viewModelScope.launch {
            try {
                repository.updateCustomGroupBio(groupId, bio.trim())
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_update_group_bio))
            }
        }
    }

    /** بيضيف أعضاء جدد للجروب (مشرفين بس) */
    fun addMembersToGroup(groupId: String, newMemberIds: List<String>) {
        if (newMemberIds.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.addMembersToCustomGroup(groupId, newMemberIds)
                val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                val names = users.value.filter { it.uid in newMemberIds }.joinToString(I18n.s(R.string.list_separator)) { it.displayName.ifBlank { I18n.s(R.string.member) } }
                repository.postCustomGroupSystemLine(groupId, me, myDisplayName.value, I18n.s(R.string.added, myDisplayName.value, names))
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_add_members))
            }
        }
    }

    fun demoteGroupAdmin(groupId: String, uid: String) {
        viewModelScope.launch {
            try { repository.demoteCustomGroupAdmin(groupId, uid) } catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.failed_2)) }
        }
    }
    fun setGroupCommunity(groupId: String, name: String) {
        viewModelScope.launch {
            try { repository.setCustomGroupCommunity(groupId, name) } catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.failed_2)) }
        }
    }
    /** بيغيّر إذن من أذونات المجموعة؛ الـ rules هي اللي بترفض لو مش مسموح */
    fun setGroupPermission(groupId: String, field: String, value: String) {
        viewModelScope.launch {
            try { repository.setCustomGroupPermission(groupId, field, value) }
            catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_change_permission)) }
        }
    }
    fun setGroupJoinApproval(groupId: String, v: Boolean) {
        viewModelScope.launch {
            try { repository.setCustomGroupJoinApproval(groupId, v) }
            catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_change_permission)) }
        }
    }
    fun setGroupOnlyAdminsSend(groupId: String, v: Boolean) {
        viewModelScope.launch {
            try { repository.setCustomGroupOnlyAdminsSend(groupId, v) } catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.failed_2)) }
        }
    }
    fun setGroupMemberTag(groupId: String, uid: String, tag: String) {
        viewModelScope.launch {
            try { repository.setCustomGroupMemberTag(groupId, uid, tag) } catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.failed_2)) }
        }
    }

    /** خروج من جروب */
    fun leaveGroup(groupId: String, myUid: String) {
        viewModelScope.launch {
            try {
                repository.postCustomGroupSystemLine(groupId, myUid, myDisplayName.value, I18n.s(R.string.left_group, myDisplayName.value))
                repository.removeCustomGroupMember(groupId, myUid)
            }
            catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_leave_group)) }
        }
    }

    /** صاحب الجروب بيشيل عضو */
    fun removeGroupMember(groupId: String, uid: String) {
        viewModelScope.launch {
            try { repository.removeCustomGroupMember(groupId, uid) }
            catch (e: Exception) { _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_remove_member)) }
        }
    }

    /** بيخلي عضو مشرف في الجروب (صاحب الجروب بس) */
    fun promoteGroupMember(groupId: String, uid: String) {
        viewModelScope.launch {
            try {
                repository.promoteCustomGroupMember(groupId, uid)
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_promote_member))
            }
        }
    }

    /** بيحذف الجروب نهائيًا (صاحب الجروب بس)؛ بيرجع true لو نجح الحذف */
    fun deleteGroup(groupId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.deleteCustomGroup(groupId)
                onDeleted()
            } catch (e: Exception) {
                _groupInfoError.value = friendlyError(e, I18n.s(R.string.couldnt_delete_group))
            }
        }
    }
}

/** حالة عملية إنشاء جروب مخصص جديد */
sealed class CreateGroupState {
    data object Idle : CreateGroupState()
    data object Loading : CreateGroupState()
    data class Success(val groupId: String) : CreateGroupState()
    data class Error(val message: String) : CreateGroupState()
}
