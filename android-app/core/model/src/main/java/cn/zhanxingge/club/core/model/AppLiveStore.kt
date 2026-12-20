package cn.zhanxingge.club.core.model

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

import cn.zhanxingge.club.core.network.*
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID
import android.content.Context

@Stable
class AppLiveStore(private val context: Context, val api: ClubApi, private val scope: CoroutineScope,
                   private val reset: (String?, String?) -> Unit, val demo:Boolean, val grants:Set<String>,
                   private val dispatch: DispatchSlot) {
    private var currentRole by mutableStateOf(AccountRole.PLAYER)
    var accountRole: AccountRole
        get() = currentRole
        set(value) {
            if (value != currentRole) {
                if (currentRole == AccountRole.TALENT) stopDispatchListening()
                clearCashier()
            }
            currentRole = value
        }
    private var closed = false
    val dispatchRevision get() = if (closed) -1 else dispatch.revision

    fun beginDispatchListening(revision: Int): DispatchSlot.Registration? {
        if (closed || revision != dispatchRevision || accountRole != AccountRole.TALENT ||
            !allows(AccountRole.TALENT) || talentOnline != true) return null
        return dispatch.start(api)
    }

    fun ownsDispatch(run: DispatchSlot.Registration) = !closed && dispatch.current === run

    fun restoreListening() {
        if (closed) return
        if (!allows(AccountRole.TALENT)) dispatch.stop()
        else if (dispatch.restore(api)) {
            accountRole = AccountRole.TALENT
            talentOnline = true
        }
    }

    fun stopDispatchListening() {
        if (!closed) dispatch.stop()
    }

    private var externalPromoter by mutableStateOf(false)
    fun allows(role: AccountRole): Boolean = when (role) {
        AccountRole.PLAYER -> true
        AccountRole.TALENT -> api.signedIn && api.club > 0 && "BOOSTER_MODE" in grants
        AccountRole.MERCHANT -> api.signedIn && api.club > 0 && "MERCHANT_MODE" in grants
        AccountRole.PROMOTER -> externalPromoter
    }
    var isDarkTheme by mutableStateOf(false)
    var themeFlipOriginX by mutableDoubleStateOf(-1.0)
    var themeFlipOriginY by mutableDoubleStateOf(-1.0)
    var themeFlipSeq by mutableIntStateOf(0)
    var homeGridMode by mutableStateOf(false)
    var t2GridMode by mutableStateOf(true)
    var p09GridMode by mutableStateOf(false)
    var p10GridMode by mutableStateOf(false)
    var clubProfile by mutableStateOf(ClubProfile())
    var userProfile by mutableStateOf(UserProfile())
    var showProfileTitleTags by mutableStateOf(true)
    var showProfileBio by mutableStateOf(true)
    var showProfileVoice by mutableStateOf(true)
    var showProfileGameCards by mutableStateOf(true)
    var showProfileStats by mutableStateOf(true)
    var showProfileFeed by mutableStateOf(true)
    var loginPhone by mutableStateOf("")
    private var entryState by mutableStateOf(ClubEntry.State())
    private val entrance = ClubEntry(api, { entryState = it }, { reset(null, null) })
    var inviteInput: String
        get() = entryState.text
        set(value) {
            if (value.length <= 256) {
                previewJob?.cancel()
                entrance.edit(value)
            }
        }
    val resolvedInvite get() = entryState.text.takeIf { entryState.clubId != null }
    val invitePreviewName get() = entryState.name
    var personalRec by mutableStateOf(true)
    var homeGameFilter by mutableStateOf("全部")
    var homePlatformFilter by mutableStateOf("全部端")
    var homePriceFilter by mutableStateOf("不限")
    var homeSortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var t2Game by mutableStateOf("全部")
    var t2TopTab by mutableStateOf("全部")
    var t2PlatformFilter by mutableStateOf("全部端")
    var t2SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var showT2Recommendations by mutableStateOf(true)
    var t3Filter by mutableStateOf("全部")
    var p07Tab by mutableStateOf("热门服务")
    var p09Game by mutableStateOf("全部")
    var p09PlatformFilter by mutableStateOf("全部端")
    var p09SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var p10SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var p10PlatformFilter by mutableStateOf("全部端")
    var p10PriceFilter by mutableStateOf("不限")
    var p10PlayerFilter by mutableStateOf("全部")
    var p17Tab by mutableStateOf("全部")
    var p24Tab by mutableStateOf("老板榜")
    var p24Period by mutableStateOf("日榜")
    var p24TalentSub by mutableStateOf("接单")
    var p26Tab by mutableStateOf("动态")
    val searchHistory = SearchHistory(context, api.signedIn)
    var searchQuery by mutableStateOf("")
    var searchPlayers by mutableStateOf(false)
    fun beginSearch(players: Boolean = false) {
        searchQuery = ""
        searchPlayers = players
        p10PlayerFilter = "全部"
        p10PriceFilter = "不限"
        p10PlatformFilter = "全部端"
        p10SortMode = ServiceSortMode.RECOMMEND
    }
    var unreadMsg by mutableStateOf(false)
    var currentAnnouncementId by mutableStateOf("")
    var showRoleSwitcherSheet by mutableStateOf(false)
    var playingVoiceId by mutableStateOf<String?>(null)
    private var selectedProductId by mutableStateOf("")
    var currentProductId: String
        get() = selectedProductId
        set(value) {
            savedPreview = null
            detail = null
            productFailed = false
            p11Addons.clear()
            p11SkuId = null
            designatedTalent = null
            selectedProductId = value
        }
    var p11SkuId by mutableStateOf<Long?>(null)
    var designatedTalent by mutableStateOf<TalentItem?>(null)
        private set

    fun designate(talent: TalentItem, service: ServiceItem) {
        currentProductId = service.id
        designatedTalent = talent
    }

    var p11SkuName by mutableStateOf("")
    var p11BasePrice by mutableLongStateOf(0L)
    private var selectedTalentId by mutableStateOf("")
    private var searchedTalent by mutableStateOf<TalentItem?>(null)
    var currentTalentId: String
        get() = selectedTalentId
        set(value) {
            searchedTalent = null
            selectedTalentId = value
        }
    val selectedTalent get() = searchedTalent ?: talents.find { it.id == currentTalentId }
    var checkout by mutableStateOf(CheckoutDraft())
    var cashier by mutableStateOf<PaymentTarget?>(null)
        private set
    var receipt by mutableStateOf<PaymentTarget?>(null)
        private set
    private var pendingChat by mutableStateOf<ChatTarget?>(null)
    var chatTarget: ChatTarget?
        get() = pendingChat
        set(value) {
            contactCard = null
            pendingChat = value
        }
    private var onDuty by mutableStateOf<Boolean?>(null)
    var talentOnline: Boolean?
        get() = onDuty
        set(value) {
            onDuty = value
            if (value != true && !closed && dispatch.current != null) {
                dispatch.current?.port?.deny()
                dispatch.stop()
            }
        }
    var w1Filter by mutableStateOf("全部")
    var w2Tab by mutableStateOf("进行中")
    var w13Voice by mutableStateOf(true)
    var w13Auto by mutableStateOf(true)
    var w13MinPrice by mutableIntStateOf(20)
    var talentBalance by mutableLongStateOf(0L)
    var currentW3Id by mutableStateOf("")
    var staffDutyOnline by mutableStateOf<Boolean?>(null)
    var m15Mode by mutableStateOf("tiered")
    var m15T0 by mutableStateOf(true)
    var m15T30 by mutableStateOf(true)
    var m15T60 by mutableStateOf(true)
    var m15HighThreshold by mutableStateOf("300")
    var m2Tab by mutableStateOf("原路退款")
    var m3Tab by mutableStateOf("接待队列")
    var m3PerfPeriod by mutableStateOf("日榜")
    var m4Tab by mutableStateOf("商品")
    var prTab by mutableStateOf("总览")
    var alertPenetrate by mutableStateOf(true)
    var activeCsBossId by mutableStateOf("")
    var activeDialog by mutableStateOf<ConfirmDialogState?>(null)
    var activeToast by mutableStateOf<ToastState?>(null)
    val joinedClubs = mutableStateListOf<ClubOption>()
    val userGames = mutableStateListOf<GameCard>()
    val onboardGames = mutableStateListOf<String>()
    val devices = mutableStateListOf<LoginDevice>()
    val p11Addons = mutableStateListOf<Long>()
    val likedTalents = mutableStateListOf<String>()
    var savedProducts by mutableStateOf<Map<String, SavedProduct>>(emptyMap())
        private set
    val likedServices get() = savedProducts.keys
    private var savedProductsJob: Job? = null
    var savedProductsLoading by mutableStateOf(false)
        private set
    var savedProductsFailed by mutableStateOf(false)
        private set
    var savedPreview by mutableStateOf<ServiceItem?>(null)
        private set
    val services = mutableStateListOf<ServiceItem>()
    val talents = mutableStateListOf<TalentItem>()
    private var rosterJob: Job? = null
    var rosterLoading by mutableStateOf(false)
        private set
    var rosterFailed by mutableStateOf(false)
        private set
    val announcements = mutableStateListOf<AnnouncementItem>()
    val pendingTalents = mutableStateListOf<PendingTalent>()
    val cart = mutableStateListOf<CartItem>()
    val orders = mutableStateListOf<OrderItem>()
    val recentChats = mutableStateListOf<ConversationPreview>()
    var chatRevision by mutableIntStateOf(0)
    var cartDetails by mutableStateOf<Map<String,JsonObject>>(emptyMap())
    var basket by mutableStateOf<List<CheckoutDraft>>(emptyList())
    var orderFocus by mutableStateOf("")
    var contactCard by mutableStateOf<Pair<String,Long>?>(null)
    val w13Days = mutableStateListOf<Int>()
    val w13Games = mutableStateListOf<String>()
    val hallOrders = mutableStateListOf<HallOrder>()
    val myTalentOrders = mutableStateListOf<TalentOrder>()
    val coopInvites = mutableStateListOf<CoopInvite>()
    val merchantRefunds = mutableStateListOf<RefundRequest>()
    val csQueue = mutableStateListOf<CsQueueItem>()
    val m32Messages = mutableStateListOf<ChatMessage>()
    val lockedBosses = mutableStateListOf<LockedBoss>()
    val staffList = mutableStateListOf<StaffMember>()
    val sysPerms = mutableStateMapOf<String,Boolean>()
    val w13EventModes = mutableStateMapOf<String,String>()
    fun triggerInkDropThemeFlip(originX: Float = -1f, originY: Float = -1f) {
        themeFlipOriginX = originX.toDouble()
        themeFlipOriginY = originY.toDouble()
        themeFlipSeq += 1
    }

    fun showToast(message: String, tone: ToastTone = ToastTone.INFO) {
        activeToast = ToastState(message, tone, System.currentTimeMillis())
    }

    fun dismissToast() {
        activeToast = null
    }

    fun showConfirm(
        title: String,
        description: String,
        confirmText: String = "确定",
        cancelText: String? = "取消",
        danger: Boolean = false,
        onConfirm: (() -> Unit)? = null
    ) {
        activeDialog = ConfirmDialogState(title, description, confirmText, cancelText, danger, onConfirm)
    }

    fun dismissDialog() {
        activeDialog = null
    }

    private val responses = android.util.LruCache<String,JsonElement>(80)
    private val running = mutableSetOf<String>()
    private val booster = api.at(api.club,Mode.BOOSTER_MODE)
    private val merchant = api.at(api.club,Mode.MERCHANT_MODE)
    private val trade = if (demo) "demo/" else ""
    val simulation = "官方体验模拟单，不产生真实扣款"
    var level by mutableIntStateOf(0)
    var points by mutableIntStateOf(0)
    var levelIconUrl by mutableStateOf("")
    val nextLevel: Int?
        get() = tiers.filter { it.num("level") > level }.minByOrNull { it.num("level") }
            ?.num("requiredExp")?.toInt()?.takeIf { it > 0 }
    val nextLevelTitle: String
        get() = tiers.filter { it.num("level") > level }.minByOrNull { it.num("level") }
            ?.str("title").orEmpty()
    val memberTitle: String
        get() = tiers.firstOrNull { it.num("level") == level.toLong() }?.str("title").orEmpty()
    fun tierIconUrl(levelNo: Int): String =
        tiers.firstOrNull { it.num("level") == levelNo.toLong() }
            ?.str("iconUrl").orEmpty()
            .let { if (it.isBlank()) "" else api.storeImage(it) }
    var tiers by mutableStateOf<List<JsonObject>>(emptyList())
    var company by mutableStateOf("")
    var credit by mutableStateOf("")
    var categories by mutableStateOf(listOf("全部"))
    var platforms by mutableStateOf(listOf("全部端"))
    var banners by mutableStateOf<List<LiveBanner>>(emptyList())
    var entryConfig by mutableStateOf(AppEntryConfig())
    var homeShortcuts by mutableStateOf<List<HomeShortcutItem>>(emptyList())
        private set
    var detail by mutableStateOf<Detail?>(null)
    private var player: android.media.MediaPlayer? = null
    private var voiceJob:Job?=null
    private var previewJob: Job? = null
    private var inboxJob: Job? = null
    private var ordersJob: Job? = null
    private var productJob: Job? = null
    var productFailed by mutableStateOf(false)
        private set
    var ordersLoading by mutableStateOf(false)
        private set
    var ordersFailed by mutableStateOf(false)
        private set
    var inboxLoading by mutableStateOf(false)
        private set
    var inboxFailed by mutableStateOf(false)
        private set
    var boosterName by mutableStateOf("")
    var boosterId by mutableStateOf("")
    var boosterShare by mutableStateOf("")
    val boosterCard get() = if (demo) null else talents.find { it.id == boosterId }
    private val image = ImageKey.AVATAR_DOODLE
    private fun <T> MutableList<T>.replaceAllWith(data: List<T>) {
        if (this != data) { clear(); addAll(data) }
    }
    private fun run(key:String, action:suspend ()->Unit) {
        if (!running.add(key)) return
        scope.launch {
            try { action() }
            catch(e:CancellationException){ throw e }
            catch(e:Exception){ showToast((e as? Rejected)?.message ?: "连接失败，请重试",ToastTone.WARN) }
            finally { running.remove(key) }
        }
    }
    private fun read(path:String, client:ClubApi=api, apply:(JsonElement)->Unit) {
        val key="${client.club}:${client.mode}:$path"
        responses.get(key)?.let(apply)
        run(key) {
            val result=client.get(path)
            currentCoroutineContext().ensureActive()
            responses.put(key,result)
            apply(result)
        }
    }
    fun close(rotateForeground: Boolean = false) {
        if (closed) return
        closed = true
        if (rotateForeground && accountRole == AccountRole.TALENT && allows(AccountRole.TALENT) && talentOnline == true)
            dispatch.park(api)
        else dispatch.stop()
        clearCashier()
        savedProductsJob?.cancel()
        favoritesJob?.cancel()
        catalogJob?.cancel()
        cartJob?.cancel()
        cart.clear()
        cartDetails = emptyMap()
        basket = emptyList()
        savedProducts = emptyMap()
        savedPreview = null
        rosterJob?.cancel()
        productJob?.cancel()
        ordersJob?.cancel()
        inboxJob?.cancel()
        orders.clear()
        orderFocus = ""
        designatedTalent = null
        chatTarget = null
        recentChats.clear()
        unreadMsg = false
        detail = null
        searchQuery = ""
        searchedTalent = null
        likedTalents.clear()
        talents.clear()
        voiceJob?.cancel(); player?.release(); responses.evictAll()
        listOf(api,booster,merchant).forEach { it.close() }
    }
    fun login(password:String) = run("login") {
        val account = loginPhone.trim()
        val payload = if (account.matches(Regex("1[3-9][0-9]{9}"))) {
            body("phone" to account, "password" to password)
        } else {
            body("bossShortId" to account, "password" to password)
        }
        val res = api.write(API+"auth/password-login", payload)
        reset(res.str("accessToken"), res.str("refreshToken"))
    }
    fun acceptLogin(accessToken: String, refreshToken: String = "") {
        require(accessToken.isNotBlank())
        reset(accessToken, refreshToken)
    }
    fun logout() {
        stopDispatchListening()
        reset("", "")
    }
    fun resolve() {
        previewJob?.cancel()
        previewJob=scope.launch {
            try { entrance.resolve() }
            catch(e:CancellationException){throw e}
            catch(e:Exception){showToast((e as? Rejected)?.message ?: "识别失败，请重试",ToastTone.WARN)}
        }
    }
    fun join() = run("change-club") {
        if(entryState.clubId==null)return@run showToast("请先识别邀请码")
        stopDispatchListening()
        entrance.join()
    }
    var previewAfterSwitch: Long? = null
        private set
    fun switchClub(target: Long, preview: Boolean = false) = run("change-club") {
        if (joinedClubs.none { it.id == target && it.active }) throw Rejected(40301)
        stopDispatchListening()
        previewAfterSwitch = target.takeIf { preview }
        try { entrance.switch(target) } finally { previewAfterSwitch = null }
    }
    fun updateClub(target: Long, pinned: Boolean? = null, muted: Boolean? = null) = run("change-club") {
        val current = joinedClubs.singleOrNull { it.id == target } ?: throw Rejected(40301)
        entrance.preferences(target, pinned, muted)
        val changed = current.copy(pinned = pinned ?: current.pinned, muted = muted ?: current.muted)
        joinedClubs.replaceAllWith(joinedClubs.map { if (it.id == target) changed else it }.sortedByDescending { it.pinned })
        showToast("已更新「${current.name}」的设置")
    }
    suspend fun checkDeparture(target: Long): ClubEntry.Departure {
        if (joinedClubs.none { it.id == target }) throw Rejected(40301)
        return entrance.checkDeparture(target)
    }
    fun leaveClub(confirmed: ClubEntry.Departure) = run("change-club") {
        if (joinedClubs.none { it.id == confirmed.target }) throw Rejected(40301)
        if (confirmed.target == api.club) stopDispatchListening()
        entrance.leave(confirmed)
    }
    val canEnterClub get() = api.signedIn && if (demo) {
        joinedClubs.isEmpty() && entryConfig.officialDemoEnabled
    } else joinedClubs.any { it.id == api.club && it.active }

    fun start(init:JsonElement) {
        if (!api.signedIn || !init.authenticatedBootstrap()) return
        externalPromoter = init.canRefer(api.club, api.signedIn)
        entryConfig = AppEntryConfig(init.demoTitleFor(api.club).orEmpty())
        joinedClubs.replaceAllWith(init.rows("clubs").filter { it.num("clubId") > 0 }.map {
            ClubOption(it.str("clubName"), it.num("clubId"), it.str("nickname"), it.str("memberLevel"),
                it.flag("pinned"), it.flag("muteNotifications"), it.flag("merchant"), it.flag("booster"),
                it.str("status") == "ACTIVE",
                memberLevelNo = it.num("memberLevelNo").toInt(),
                memberLevelIconUrl = it.str("memberLevelIconUrl").let { u -> if (u.isBlank()) "" else api.storeImage(u) })
        })
        if (!canEnterClub) return
        refresh()
        run("socket") {
            while (currentCoroutineContext().isActive) {
                api.messages().collect { chatRevision++; inbox() }
                delay(4000)
                inbox(); chatRevision++
            }
        }
    }
    private var storefrontJob: Job? = null
    var storefrontFailed by mutableStateOf(false)
        private set

    // A removed poster is not a fallback. Cancel stale reads, including those started before a merchant edit.
    fun refreshStorefront() {
        storefrontJob?.cancel()
        storefrontFailed = false
        storefrontJob = scope.launch {
            try {
                val info = api.storeDetails()
                currentCoroutineContext().ensureActive()
                clubProfile = clubProfile.copy(
                    hours = info.hours,
                    priceListUrl = info.priceListUrl
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                clubProfile = clubProfile.copy(hours = "", priceListUrl = "")
                storefrontFailed = true
            }
        }
    }

    private var catalogJob: Job? = null
    var catalogLoading by mutableStateOf(false)
        private set
    var catalogFailed by mutableStateOf(false)
        private set

    fun refreshCatalog() {
        if (closed) return
        catalogJob?.cancel()
        catalogLoading = true
        catalogFailed = false
        catalogJob = scope.launch {
            try {
                val home = api.get(STORE + "home")
                currentCoroutineContext().ensureActive()
                if (closed || !api.policyActive || home.child("club").num("clubId") != api.club) throw Rejected(40301)
                applyCatalog(home)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                catalogFailed = true
                if (e is Rejected || !api.policyActive) {
                    services.clear()
                    categories = listOf("全部")
                    platforms = listOf("全部端")
                    banners = emptyList()
                    homeShortcuts = emptyList()
                }
            } finally {
                if (isActive) catalogLoading = false
            }
        }
    }

    private suspend fun applyCatalog(h: JsonElement) = with(h) {
            val c=h.child("club")
            company=c.str("company"); credit=c.str("creditCode")
            clubProfile=clubProfile.copy(name=c.str("clubName"),intro=c.str("notice"),notice=c.str("notice"),score=c.str("rating"),
                logoUrl=api.storeImage(c.str("logoUrl")))
            banners=h.rows("banners").map { LiveBanner(it.str("title"),it.str("imageUrl"),it.storeBannerProduct().orEmpty()) }
            homeShortcuts = h.storeShortcutRows().orEmpty().map { sc ->
                HomeShortcutItem(sc.num("slotNo").toInt(), sc.str("title").trim(),
                    sc.str("iconKey").ifBlank { "PRICE" }, sc.str("actionType"), sc.str("actionTarget"))
            }
            if (announcements.isEmpty()) announcements.replaceAllWith(h.rows("announcements").map(::announcement))
            val cats=h.rows("categories").associate { it.str("categoryId") to it.str("name") }
            fun products(rows:List<JsonObject>) {
                val source=rows.map {
                    ServiceItem(it.str("productId"),cats[it.str("categoryId")].orEmpty(),it.str("game"),
                        it.str("title"),it.str("description"),it.num("priceCents"),image,
                        salesLabel="已售 "+it.str("salesCount"),skuId=it.num("skuId"),hot=it.flag("hot"),
                        platform=it.str("platform"),salesCount=it.num("salesCount").toInt(),imageUrl=it.str("imageUrl"))
                }
                categories = (listOf("全部") + source.map { it.game }.filter(String::isNotBlank)).distinct()
                platforms = (listOf("全部端") + source.map { it.platform }.filter(String::isNotBlank)).distinct()
                services.replaceAllWith(source)
            }
            val initial = h.rows("products")
            if (initial.size < 20) {
                products(initial)
                return@with
            }
            if (services.isEmpty()) products(initial)
            val rows = mutableListOf<JsonObject>()
            var page = 1
            do {
                val batch = api.get(STORE + "products?pageSize=100&page=" + page++).rows("items")
                currentCoroutineContext().ensureActive()
                if (closed || !api.policyActive) throw Rejected(40301)
                rows.addAll(batch)
            } while (batch.size == 100)
            products(rows.distinctBy { it.str("productId") })
    }

    fun refresh() {
        refreshStorefront()
        refreshCatalog()
        refreshTalents()
        read(STORE+"announcements?pageSize=100") { data ->
            announcements.replaceAllWith(data.rows().map(::announcement))
        }
        if(api.signedIn) {
            profile(); favorites(); refreshSavedProducts(); loadCart(); loadOrders(); inbox()
            if(accountRole==AccountRole.TALENT) work()
            if(accountRole==AccountRole.MERCHANT) reviews()
        }
    }
    fun announcement(j:JsonObject)=AnnouncementItem(j.str("announcementId"),j.str("category").ifBlank{"公告"},
        j.str("title"),j.str("summary"),j.str("publishedAt").take(10),j.str("author"),j.str("readCount"),j.flag("pinned"),
        coverUrl=api.storeImage(j.str("coverUrl")),sections=j.str("body").lines().filter { it.isNotBlank() }.map { "" to it },
        highlights=(j["highlights"] as? JsonArray)?.map{it.jsonPrimitive.content} ?: listOfNotNull(j.str("highlight").takeIf(String::isNotEmpty)),
        ctaLabel=j.str("cta").ifBlank {null})
    suspend fun openNoticeProduct(notice: StoreNotice, open: () -> Unit) {
        val id = notice.checkedTarget(api, currentAnnouncementId)
        currentCoroutineContext().ensureActive()
        if (id == notice.targetFor(api, currentAnnouncementId)) openStoreProduct(id, false, open, notice)
    }

    fun product(id: String) {
        productJob?.cancel()
        productFailed = false
        if (savedPreview?.id == id && detail?.id == id) return
        productJob = scope.launch {
            try {
                val product = readProduct(id)
                if (!closed && currentProductId == id && savedPreview == null) selectProduct(id, product)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isActive && currentProductId == id && savedPreview == null) productFailed = true
            }
        }
    }

    private suspend fun readProduct(id: String): JsonElement {
        if (id.toLongOrNull()?.let { it > 0 && it.toString() == id } != true) throw Rejected(40000)
        val product = api.get(STORE + "products/$id")
        currentCoroutineContext().ensureActive()
        if (closed || !api.policyActive) throw Rejected(40301)
        val skus = product.rows("skus")
        if (skus.isEmpty()) throw Rejected(40320)
        if (product.str("productId") != id || skus.any {
                it.str("productId") != id || it.num("skuId") <= 0 || it.num("priceCents") <= 0
            }) throw Rejected(40907)
        return product
    }

    private fun selectProduct(id: String, product: JsonElement) {
        val fresh = productDetail(id, product)
        val sku = fresh.skus.first()
        savedPreview = ServiceItem(id, product.str("game"), product.str("platform"), product.str("title"),
            product.str("description"), sku.cents, image, skuId = sku.id,
            salesLabel = product.str("salesCount").takeIf { it.isNotBlank() }?.let { "已售 $it" }.orEmpty(),
            platform = product.str("platform"), imageUrl = product.str("imageUrl"))
        detail = fresh
        p11BasePrice = sku.cents
    }

    private fun productDetail(id: String, j: JsonElement) = Detail(id,
        j.rows("skus").map { Sku(it.num("skuId"),it.str("name"),it.num("priceCents"),it.str("unit")) },
        (listOf(j.str("imageUrl"))+j.rows("photos").map { it.str("imageUrl") }).filter { it.isNotBlank() }.distinct(),
        j.rows("addons").map { Sku(it.num("addonId"),it.str("name"),it.num("priceCents")) })
    suspend fun rank(boss: Boolean, periodLabel: String, positive: Boolean): RankingSnapshot {
        val period = when (periodLabel) {
            "日榜" -> "DAY"
            "周榜" -> "WEEK"
            "月榜" -> "MONTH"
            "总榜" -> "ALL"
            else -> throw Rejected(40000)
        }
        val type = if (boss) "BOSS" else "PLAYER"
        val metric = if (!boss && positive) "RATING_POPULARITY" else "ORDERS_HEAT"
        val unit = if (boss) "CENTS" else if (positive) "POSITIVE_REVIEWS" else "ORDERS"
        val data = api.get(STORE + "rankings?type=$type&period=$period&subType=$metric").jsonObject
        currentCoroutineContext().ensureActive()
        if (closed || !api.policyActive) throw Rejected(40301)
        if (data.str("unit") != unit || data["items"] !is JsonArray) throw Rejected(40907)
        val hidden = boss && userProfile.hideWealth
        fun entry(row: JsonObject): RankingEntry {
            val number = row.num("positionNo")
            val score = row.num("score")
            if (number <= 0 || score <= 0) throw Rejected(40907)
            val label = if (boss) "¥${score.toYuan()}" else if (positive) "$score 条" else "$score 单"
            return RankingEntry(
                position = number,
                name = row.str("name"),
                avatarUrl = api.storeImage(row.str("avatarUrl")),
                score = label,
                level = row.num("memberLevelNo").toInt(),
                memberLevel = row.str("memberLevel"),
                levelIconUrl = row.str("memberLevelIconUrl").let { u -> if (u.isBlank()) "" else api.storeImage(u) }
            )
        }
        val mine = data.child("me")
        val rows = data.rows("items").filterNot { hidden && (it.flag("isMe") || it.num("positionNo") == mine.num("positionNo")) }
        if (rows.map { it.num("positionNo") }.distinct().size != rows.size) throw Rejected(40907)
        return RankingSnapshot(rows.map(::entry), if (hidden || mine.isEmpty()) null else entry(mine),
            java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")))
    }
    var profileLoading by mutableStateOf(true)
        private set

    fun profile() = run("load-profile") {
        profileLoading = true
        try {
            val profile = api.get(API + "profile")
            currentCoroutineContext().ensureActive()
            if (closed || !api.policyActive) return@run
            applyProfile(profile)
        } finally {
            profileLoading = false
        }
    }

    private fun applyProfile(p: JsonElement) {
        userProfile=UserProfile(nick=p.str("nickname"),shortId=p.str("bossShortId"),gender=p.str("gender"),
            birthday=p.str("birthday"),city=p.str("city"),bio=p.str("signature"),hideWealth=p.flag("wealthStealth"),
            avatarUrl=p.str("avatarUrl"),backgroundUrl=p.str("backgroundUrl"))
        points=p.num("points").toInt(); level=p.num("level").toInt()
        levelIconUrl=p.str("levelIconUrl").let { u -> if (u.isBlank()) "" else api.storeImage(u) }
        tiers=p.rows("tiers")
        showProfileGameCards=p.flag("showGames")
        read(API+"game-cards") { rows->userGames.replaceAllWith(rows.rows().map {
            GameCard(it.str("game"),it.str("region").ifBlank { it.str("nickname") },it.str("tier"),showProfileGameCards)
        }) }
    }
    fun renameHere(nickname: String, done: () -> Unit) = run("profile") {
        if (!api.signedIn || api.club <= 0) throw Rejected(40301)
        val saved = api.write(API + "profile", body("nickname" to nickname), "PUT")
        currentCoroutineContext().ensureActive()
        if (saved.str("nickname") != nickname) throw Rejected(40907)
        userProfile = userProfile.copy(nick = nickname)
        val index = joinedClubs.indexOfFirst { it.id == api.club }
        if (index >= 0) joinedClubs[index] = joinedClubs[index].copy(nickname = nickname)
        profile()
        done()
    }
    fun edit(p:UserProfile=userProfile,show:Boolean?=null,done:()->Unit={})=run("profile") {
        api.write(API+"profile",body("nickname" to p.nick,"gender" to p.gender,"city" to p.city,"signature" to p.bio,
            "birthday" to p.birthday.takeIf { it.isNotBlank() },"wealthStealth" to p.hideWealth,"showGames" to show),"PUT")
        profile();done()
    }
    fun upload(uri:android.net.Uri,bg:Boolean,done:()->Unit)=run("upload") {
        val file=withContext(Dispatchers.IO) {
            val data=context.contentResolver.openInputStream(uri)!!.use { input->
                val buffer=ByteArray(16384)
                val out=java.io.ByteArrayOutputStream()
                while(true) {
                    val n=input.read(buffer)
                    if(n<0)break
                    if(out.size()+n>5242880)throw Rejected(41300)
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
            api.upload(data,context.contentResolver.getType(uri).orEmpty(),true)
        }
        api.write(API+"profile",body("nickname" to userProfile.nick,(if(bg)"backgroundId" else "avatarMediaId") to file.num("mediaId")),"PUT")
        profile();done()
    }
    fun saveGame(name:String,area:String,tier:String,gameId:String)=run("game") {
        api.write(API+"game-cards",body("game" to name,"nickname" to gameId,"region" to area,"tier" to tier),"PUT");profile()
    }
    fun refreshSavedProducts() {
        if (!api.signedIn || api.club <= 0) return
        savedProductsJob?.cancel()
        savedProductsLoading = true
        savedProductsFailed = false
        savedProductsJob = scope.launch {
            try {
                val rows = api.savedProducts()
                currentCoroutineContext().ensureActive()
                savedProducts = rows
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                savedProducts = emptyMap()
                savedProductsFailed = true
            } finally {
                if (isActive) savedProductsLoading = false
            }
        }
    }

    fun setProductFavorite(id: String, saved: Boolean) = run("save-product/$id") {
        if (savedProductsFailed) {
            refreshSavedProducts()
            return@run showToast("正在更新收藏，请稍后重试")
        }
        if (savedProductsLoading) return@run showToast("收藏同步中")
        savedProductsLoading = true
        try {
            api.setProductFavorite(id.toLong(), saved)
            currentCoroutineContext().ensureActive()
            showToast(if (saved) "已收藏" else "已取消收藏", ToastTone.SUCCESS)
        } finally {
            // 连接中断时写入结果可能不确定，一律以同店服务端列表为准。
            if (currentCoroutineContext().isActive) refreshSavedProducts()
        }
    }

    // 收藏和搜索均可能命中目录首屏之外的商品。进入详情前重新读取本店商品与实际规格。
    suspend fun openSavedProduct(id: String, open: () -> Unit) = openStoreProduct(id, true, open)
    suspend fun openSearchProduct(id: String, open: () -> Unit) = openStoreProduct(id, false, open)
    suspend fun openHomeProduct(id: String, stillVisible: () -> Boolean, open: () -> Unit) =
        openStoreProduct(id, false, open, stillVisible = stillVisible)

    private suspend fun openStoreProduct(id: String, savedOnly: Boolean, open: () -> Unit,
                                         notice: StoreNotice? = null, stillVisible: () -> Boolean = { true }) {
        if (id.toLongOrNull()?.let { it > 0 && it.toString() == id } != true) throw Rejected(40000)
        if (!stillVisible() || (savedOnly && id !in likedServices) || !running.add("open-store-product")) return
        try {
            val product = readProduct(id)
            if (!stillVisible() || (savedOnly && id !in likedServices)) return
            if (notice != null && notice.targetFor(api, currentAnnouncementId) != id) throw Rejected(40907)
            currentProductId = id
            selectProduct(id, product)
            open()
        } catch (e: Rejected) {
            if (savedOnly) refreshSavedProducts()
            throw e
        } finally {
            running.remove("open-store-product")
        }
    }

    private fun talentItem(it: JsonObject): TalentItem {
        val group=it.str("groupName").ifBlank { it.str("title") }
        return TalentItem(it.str("playerId"),it.str("name"),image,
            it.str("status"),group,false,
            it.str("game"),it.str("title"),it.str("specialty"),it.num("voiceSec").toInt(),"",
            it.num("priceCents"),it.str("rating"),it.str("positiveBps").toIntOrNull()?.bpsText().orEmpty(),
            it.str("orderCount"),it.str("bio"),verified=!it.flag("displayOnly"),
            badgeTier=group,specialty=it.str("specialty"),designationBps=it.num("designationBps").toInt(),
            avatarUrl=it.str("avatarUrl"),coverImageUrl=it.str("coverUrl"),voiceUrl=it.str("voiceUrl"),serviceTypes=it.str("game"),
            album=(it["album"] as? JsonArray).orEmpty().mapNotNull { entry ->
                (entry as? JsonPrimitive)?.contentOrNull?.let(api::storeImage)?.takeIf(String::isNotBlank)
            }.distinct().take(9))
    }

    // A search hit need not be on the roster's first page. Keep it out of the T3 collection.
    suspend fun openSearchTalent(id: String, open: () -> Unit) {
        require(id.toLong() > 0)
        val profile = api.get(STORE + "players/$id").jsonObject
        currentCoroutineContext().ensureActive()
        if (closed || !api.policyActive || profile.str("playerId") != id || profile.str("name").isBlank()) throw Rejected(40907)
        currentTalentId = id
        searchedTalent = talentItem(profile)
        open()
    }

    fun refreshTalents() {
        val wanted = if (api.signedIn && t3Filter == "已关注") likedTalents.toSet() else emptySet()
        rosterJob?.cancel()
        rosterLoading = true
        rosterFailed = false
        rosterJob = scope.launch {
            try {
                val rows = api.playerRoster(wanted)
                currentCoroutineContext().ensureActive()
                talents.replaceAllWith(rows.map(::talentItem))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                talents.clear()
                rosterFailed = true
                showToast("达人加载失败，请下拉重试", ToastTone.WARN)
            } finally {
                if (isActive) rosterLoading = false
            }
        }
    }

    private var favoritesJob: Job? = null
    var favoritesFailed by mutableStateOf(false)
        private set
    var favoritesLoading by mutableStateOf(false)
        private set

    fun favorites() {
        if (closed || !api.signedIn) return
        favoritesJob?.cancel()
        favoritesLoading = true
        favoritesJob = scope.launch {
            try {
                val data = api.get(API + "favorites")
                currentCoroutineContext().ensureActive()
                if (data !is JsonArray || closed || !api.policyActive) throw Rejected(40301)
                likedTalents.replaceAllWith(data.rows().map { it.str("playerId") }.distinct())
                favoritesFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                likedTalents.clear()
                favoritesFailed = true
            } finally {
                if (isActive) favoritesLoading = false
            }
        }
    }

    fun favorite(id: String) = run("favorite/$id") {
        if (!api.signedIn || closed) return@run
        if (favoritesLoading) return@run showToast("正在同步关注")
        if (favoritesFailed) {
            favorites()
            return@run showToast("正在重新同步关注，请稍后重试")
        }
        val adding = id !in likedTalents
        try {
            api.write(API + "favorites/$id", method = if (adding) "PUT" else "DELETE")
            currentCoroutineContext().ensureActive()
            showToast(if (adding) "已关注" else "已取消关注", ToastTone.SUCCESS)
        } finally {
            if (currentCoroutineContext().isActive) favorites()
        }
    }
    fun toggleVoice(id:String) {
        voiceJob?.cancel(); player?.release();player=null
        if(playingVoiceId==id) {playingVoiceId=null;return}
        val voiceId = id.substringAfterLast('-')
        val source = if (id.startsWith("profile-t-")) selectedTalent?.takeIf { it.id == voiceId }
            else talents.find { it.id == voiceId }
        val url = source?.voiceUrl.orEmpty()
        if(url.isBlank())return showToast("暂无语音")
        playingVoiceId=id
        voiceJob=scope.launch {
            val f=java.io.File.createTempFile("voice",null,context.cacheDir)
            try {
                val data=api.media(url)
                withContext(Dispatchers.IO){f.writeBytes(data)}
                player=android.media.MediaPlayer().apply {
                    setDataSource(f.path);setOnPreparedListener { it.start() }
                    setOnCompletionListener { playingVoiceId=null;it.release();player=null }
                    setOnErrorListener { mp,_,_-> playingVoiceId=null;mp.release();player=null;true }
                    prepareAsync()
                }
            } catch (e:CancellationException){throw e}
              catch (e:Exception){playingVoiceId=null;showToast("语音加载失败")}
            finally { f.delete() }
        }
    }
    private var cartJob: Job? = null
    private var cartLoaded by mutableStateOf(false)
    var cartLoading by mutableStateOf(false)
        private set
    var cartWriting by mutableStateOf(false)
        private set
    var cartError by mutableStateOf("")
        private set
    val cartReady get() = cartLoaded && !closed && api.signedIn && api.policyActive && !cartLoading && !cartWriting && cartError.isEmpty()

    fun loadCart() {
        if (closed || !api.signedIn || cartWriting) return
        cartJob?.cancel()
        cartLoading = true
        cartJob = scope.launch { readCart() }
    }

    private suspend fun readCart(): Boolean {
        cartLoading = true
        try {
            val data = api.get(API + "cart") as? JsonArray ?: throw Rejected(50000)
            currentCoroutineContext().ensureActive()
            if (closed || !api.policyActive) throw Rejected(40301)
            val rows = data.rows()
            val details = rows.associateBy { it.str("skuId") }
            if (details.size != data.size || rows.any {
                    it.num("skuId") <= 0 || it.num("productId") <= 0 || it.num("quantity") !in 1L..99L ||
                        it.num("priceCents") <= 0 || it["addonIds"] !is JsonArray
                }) throw Rejected(50000)
            val checked = cart.filter { it.checked }.map { it.uid }.toSet()
            val items = rows.map {
                val id = it.str("skuId")
                val sku = listOf(it.str("name"), it.str("addonNames")).filter(String::isNotBlank).joinToString(" · ")
                CartItem(id, it.str("productId"), it.str("title"), sku, it.num("priceCents"), it.num("quantity").toInt(),
                    id in checked && it.flag("available"), image, it.str("imageUrl"))
            }
            cartDetails = details
            cart.replaceAllWith(items)
            cartLoaded = true
            cartError = ""
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (!api.policyActive || (e is Rejected && e.code in setOf(40100, 40301, 40302))) {
                cart.clear()
                cartDetails = emptyMap()
            }
            cartError = (e as? Rejected)?.message ?: "购物车未能更新"
            return false
        } finally {
            if (currentCoroutineContext().isActive) cartLoading = false
        }
    }

    fun putCart(id: String, n: Int, addons: List<Long>? = null) {
        if (n !in 0..99) return showToast("每项最多 99 份")
        if ((addons == null || cartError.isNotEmpty()) && !cartReady) {
            if (!cartLoading && !cartWriting) loadCart()
            return showToast("正在同步购物车，请稍后重试")
        }
        mutateCart(false) {
            if (n > 0) api.write(API + "cart/$id", body("quantity" to n,
                "addonIds" to addons?.let { JsonArray(it.map(::JsonPrimitive)) }), "PUT")
            else api.write(API + "cart/$id", method = "DELETE")
        }
    }

    fun clearCart(confirmed: List<CartItem>) {
        if (!cartReady || cart.toList() != confirmed) return showToast("购物车已变化，请重新确认")
        mutateCart(true) {
            confirmed.forEach {
                currentCoroutineContext().ensureActive()
                api.write(API + "cart/${it.uid}", method = "DELETE")
            }
        }
    }

    // A failed write may have reached the server. Only a fresh read can restore checkout.
    private fun mutateCart(clearing: Boolean, write: suspend () -> Unit) {
        if (closed || !api.signedIn || !api.policyActive) return
        if (cartWriting) return showToast("正在更新购物车")
        cartJob?.cancel()
        cartWriting = true
        cartJob = scope.launch {
            try {
                val error = try {
                    write()
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e
                }
                currentCoroutineContext().ensureActive()
                val refreshed = readCart()
                when {
                    !refreshed -> showToast("暂时无法核对购物车，请刷新后再操作", ToastTone.WARN)
                    clearing && cart.isNotEmpty() -> showToast("未全部移除，还剩 ${cart.size} 项", ToastTone.WARN)
                    error != null -> showToast((error as? Rejected)?.message ?: "操作未确认，已刷新购物车", ToastTone.WARN)
                    else -> showToast(if (clearing) "购物车已清空" else "购物车已更新")
                }
            } finally {
                cartWriting = false
            }
        }
    }
    private val path get()=API+trade+"orders"
    private fun clearCashier() {
        cashier = null
        receipt = null
    }
    fun openCashier(target: PaymentTarget) {
        check(accountRole == AccountRole.PLAYER && target.belongsTo(api))
        receipt = null
        cashier = target
    }
    fun resumeCashier(order: OrderItem): Boolean {
        val id = order.id.toLongOrNull() ?: return false
        if (order.status != "待支付" || accountRole != AccountRole.PLAYER || order !in orders) return false
        val target = try { PaymentTarget.resume(api, id, order.amount) }
            catch (_: IllegalArgumentException) { return false }
        openCashier(target)
        return true
    }
    private fun paid(selected: PaymentTarget, verified: PaymentTarget): Boolean {
        if (cashier !== selected || !verified.belongsTo(api) || accountRole != AccountRole.PLAYER) return false
        receipt = verified
        cashier = null
        p17Tab = "全部"
        loadOrders()
        return true
    }
    fun confirmed(selected: PaymentTarget, result: WeChatCashier.Snapshot) =
        !demo && result.phase == WeChatCashier.Phase.PAID &&
            result.selection === selected && paid(selected, result.target)

    suspend fun confirmDemo(target: PaymentTarget): Boolean {
        check(demo && cashier === target && target.belongsTo(api) && accountRole == AccountRole.PLAYER)
        val batch = target.batchId
        val endpoint = batch?.let { API+"demo/batches/$it/confirm" } ?: "$path/${target.orderId}/confirm"
        val r = api.write(endpoint, key = "demo-confirm-" + (batch ?: target.orderId))
        currentCoroutineContext().ensureActive()
        check(r.str("channel") == "DEMO_SIMULATED" && r.str("status") == "WAIT_GRAB" &&
            (if (batch != null) r.num("batchId") == batch else r.num("orderId") == target.orderId))
        return paid(target, target)
    }
    private fun orderItem(o: JsonObject): OrderItem {
        val state = o.str("status")
        if (o.num("orderId") <= 0 || o.str("amountCents").toLongOrNull() == null || state.isBlank()) throw Rejected(40907)
        val status = when (state) {
            "WAIT_PAY" -> "待支付"
            "WAIT_GRAB", "SERVING" -> "进行中"
            "WAIT_ACCEPT", "WAIT_CONFIRM" -> "待验收"
            "COMPLETED" -> "已完成"
            "REFUNDED" -> "已退款"
            "CANCELLED" -> "已取消"
            else -> state
        }
        val progress = when (state) {
            "WAIT_GRAB" -> "等待接单"
            "SERVING" -> "服务中"
            else -> status
        }
        return OrderItem(o.str("orderId"), o.str("title"), o.str("skuName"),
            talents.find { it.id == o.str("playerId") }?.name.orEmpty(), "", o.num("amountCents"),
            status, progress, o.flag("refundable") && o.num("amountCents") > 0 && state !in setOf("CANCELLED", "REFUNDED"), image,
            services.find { it.skuId > 0 && it.skuId == o.num("skuId") }?.imageUrl.orEmpty(), o.str("orderNo"), o.str("paidAt"))
    }

    // A chat card may refer to an order older than the most recent 100 rows.
    suspend fun orderForCard(id: String): OrderItem {
        require(id.toLongOrNull()?.let { it > 0 && it.toString() == id } == true)
        val row = api.get("$path/$id").jsonObject
        currentCoroutineContext().ensureActive()
        if (closed || !api.policyActive || row.str("orderId") != id) throw Rejected(40301)
        return orderItem(row)
    }

    fun loadOrders() {
        if (closed || !api.signedIn) return
        ordersJob?.cancel()
        ordersLoading = true
        ordersFailed = false
        ordersJob = scope.launch {
            try {
                val data = api.get(path)
                currentCoroutineContext().ensureActive()
                if (closed || !api.policyActive || data !is JsonArray) throw Rejected(40301)
                orders.replaceAllWith(data.rows().map(::orderItem))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                orders.clear()
                ordersFailed = true
            } finally {
                if (isActive) ordersLoading = false
            }
        }
    }
    fun action(selected: OrderItem, step: String) = run("order/${selected.id}") {
        if (closed || accountRole != AccountRole.PLAYER || !api.signedIn || selected !in orders) {
            return@run showToast("请切回玩家身份并刷新订单", ToastTone.WARN)
        }
        val fresh = orderForCard(selected.id)
        if (accountRole != AccountRole.PLAYER || !api.signedIn) return@run
        val allowed = when (step) {
            "refunds" -> fresh.refundable
            "cancel" -> fresh.status == "待支付"
            "accept" -> fresh.status == "待验收"
            else -> false
        }
        if (!allowed || fresh.amount != selected.amount || fresh.progress != selected.progress) {
            loadOrders()
            return@run showToast("订单已更新，请重新确认", ToastTone.WARN)
        }
        val request = if (step == "refunds") body("amountCents" to selected.amount, "reason" to "玩家申请原路退回") else body()
        api.write("$path/${selected.id}/$step", request)
        loadOrders()
        showToast("已提交")
    }
    fun work() {
        read(BOOSTER+"me",booster) {
            boosterId=it.str("playerId"); boosterName=it.str("name")
            boosterShare=it.str("shareBps").toIntOrNull()?.bpsText().orEmpty()
            talentOnline=it.str("status")=="ON_DUTY";talentBalance=it.num("availableCents")
        }
        read(BOOSTER+trade+"hall/orders",booster){ data->
            hallOrders.replaceAllWith(data.rows().map {
                HallOrder(it.str("orderId"),it.str("skuName"),it.flag("urgent"),it.num("playerId")>0,it.str("title"),it.num("amountCents"))
            })
        }
        read(BOOSTER+trade+"orders",booster){ data->
            myTalentOrders.replaceAllWith(data.rows().map {
                TalentOrder(it.str("orderId"),it.str("title"),it.num("amountCents"),true,emptyList(),when(it.str("status")){
                    "SERVING"->"履约中"; "WAIT_ACCEPT","WAIT_CONFIRM"->"已提验收";"COMPLETED"->"已完成";else->it.str("status")
                })
            })
        }
    }
    fun duty(on:Boolean,staff:Boolean=false)=run("duty") {
        val client=if(staff)merchant else booster
        if (!staff) stopDispatchListening()
        val result=client.write(client.root+(if(staff)"staff/me/" else "")+"duty-status",body("status" to if(on)"ON_DUTY" else "OFF_DUTY"),"PUT")
        if (!staff) {
            talentOnline=result.str("status")=="ON_DUTY"
            responses.remove("${booster.club}:${booster.mode}:${BOOSTER}me")
        }
        if(staff)reviews() else work()
    }
    fun grab(id:String,done:()->Unit)=run("grab") {
        booster.write(BOOSTER+trade+"hall/orders/$id/grab");currentW3Id=id;work();done()
    }
    fun progress(id:String,finish:Boolean)=run("progress") {
        val step=if(finish)"complete" else "progress"
        booster.write(BOOSTER+trade+"orders/$id/$step",body("detail" to if(finish)"已提交验收" else "服务中"))
        work();showToast("已提交")
    }
    val csRanking=mutableStateListOf<Triple<String,ImageKey,String>>()
    fun reviews() {
        // 模拟审核人仅有 demo.*；/me 需要独立的 staff.read，不能据此阻断审核。
        if(!demo) read(MERCHANT+"me",merchant) {
            val perms=(it.jsonObject["permissions"] as? JsonArray)?.map { p->p.jsonPrimitive.content }.orEmpty()
            staffDutyOnline=(it.str("status")=="ON_DUTY").takeIf { "staff.duty" in perms }
            if("cs.rank" in perms) read(MERCHANT+"rankings/cs-performance",merchant) { rows->
                csRanking.replaceAllWith(rows.rows().map { r->Triple(r.str("name"),image,(r.num("netCents")).toYuan()) })
            }
            if("rbac.manage" in perms)read(MERCHANT+"staff",merchant){ rows->
                staffList.replaceAllWith(rows.rows().map{ r->StaffMember(r.str("staffId"),r.str("name"),r.str("status"),r.str("dutyStatus")=="ON_DUTY") })
            }
        }
        read(MERCHANT+trade+"refunds",merchant){ data->
            val pending=if(demo) setOf("PENDING_FIRST","PENDING_FINAL") else setOf("WAIT_CS_REVIEW","WAIT_MANAGER_APPROVE")
            merchantRefunds.replaceAllWith(data.rows().filter { it.str("status") in pending && (!demo || it.flag("canReview")) }.map {
                RefundRequest(it.str("refundId"),it.str("title"),it.str("orderId"),it.num("amountCents"),it.str("reason"),it.str("status"))
            })
        }
    }
    fun review(r:RefundRequest,approve:Boolean)=run("review") {
        val step=if(r.firstReview)"cs-review" else "approve-online"
        merchant.write(MERCHANT+trade+"refunds/"+r.id+"/"+step,body("approve" to approve)); reviews()
    }
    fun lockBossId(bid:String,name:String)=run("lock") {
        merchant.write(MERCHANT+"cs-locks",body("bossShortId" to bid))
        showToast("已锁定 $name")
    }
    fun inbox() {
        if (closed || !api.signedIn) return
        inboxJob?.cancel()
        inboxLoading = true
        inboxFailed = false
        inboxJob=scope.launch {
            try {
                val data = api.get(API + "conversations")
                currentCoroutineContext().ensureActive()
                if (closed || !api.policyActive || data !is JsonArray) throw Rejected(40301)
                val rows = data.rows()
                if (rows.any { it.num("conversationId") <= 0 }) throw Rejected(40907)
                recentChats.replaceAllWith(rows.map {
                    ConversationPreview(it.str("conversationId"),it.str("name"),image,it.str("preview"),
                        it.str("lastAt").take(16).replace("T"," "),it.num("unread").toInt(),online=false,
                        channel=it.str("channel"),orderId=it.str("orderId"),closed=it.flag("closed"))
                })
                unreadMsg=rows.any { it.num("unread")>0 }
            } catch(e:CancellationException){ throw e }
            catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                inboxFailed = true
                if (e is Rejected || !api.policyActive) {
                    recentChats.clear()
                    unreadMsg = false
                }
            } finally {
                if (isActive) inboxLoading = false
            }
        }
    }
    fun markAllRead()=run("read-all") {
        api.write(API+"conversations/read-all")
        inbox()
        showToast("已全部标为已读",ToastTone.SUCCESS)
    }
}
