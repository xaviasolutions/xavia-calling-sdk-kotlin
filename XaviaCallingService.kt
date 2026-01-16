package com.xavia.calling.sdk

import android.content.Context
import android.util.Log
import io.socket.client.IO
import io.socket.client.Socket
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import java.util.concurrent.TimeUnit

/**
 * XaviaCallingService - Complete WebRTC implementation for Android
 * Handles all WebRTC signaling, peer connections, and media streams
 * 
 * Usage: Call XaviaCallingService.getInstance() to get the singleton instance
 */
class XaviaCallingService private constructor() {
    companion object {
        private const val TAG = "XaviaCallingService"
        
        @Volatile
        private var instance: XaviaCallingService? = null

        /**
         * Get singleton instance of XaviaCallingService
         */
        fun getInstance(): XaviaCallingService {
            return instance ?: synchronized(this) {
                instance ?: XaviaCallingService().also { instance = it }
            }
        }
    }

    // Socket and server
    private var socket: Socket? = null
    private var baseUrl: String? = null
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // WebRTC
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private val peerConnections = mutableMapOf<String, PeerConnection>() // participantId -> PC
    private val remoteStreams = mutableMapOf<String, MediaStream>()
    private var localStream: MediaStream? = null
    private var audioTrack: AudioTrack? = null
    private var videoTrack: VideoTrack? = null

    // User info
    private var userId: String? = null
    private var userName: String? = null
    private var currentCallId: String? = null
    private var currentParticipantId: String? = null
    private var iceServers: List<PeerConnection.IceServer>? = null

    // Surface rendering
    private var localSurfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoCapturer: VideoCapturer? = null

    // Context (required for WebRTC init)
    private var context: Context? = null

    // Listener
    var listener: XaviaCallingListener? = null

    /**
     * Initialize connection to backend
     */
    fun connect(context: Context, serverUrl: String, userId: String, userName: String): Promise {
        return Promise { resolve, reject ->
            try {
                // Validate inputs
                if (userName.isBlank()) {
                    throw IllegalArgumentException("Username is required")
                }

                // If already connected with same user, don't reconnect
                if (socket?.connected() == true && this.userId == userId) {
                    Log.w(TAG, "⚠️ Already connected, skipping reconnection")
                    resolve.onSuccess(Unit)
                    return@Promise
                }

                // Disconnect existing connection if different user
                if (socket != null && this.userId != userId) {
                    Log.d(TAG, "🔄 Disconnecting previous connection")
                    disconnect()
                }

                this.context = context
                baseUrl = serverUrl
                this.userId = userId
                this.userName = userName.trim()

                // Initialize WebRTC
                initializeWebRTC(context)

                Log.d(TAG, "🔌 Connecting to server: $serverUrl")

                val options = IO.Options.builder()
                    .setTransports(arrayOf("websocket", "polling"))
                    .setReconnection(true)
                    .setReconnectionAttempts(5)
                    .setReconnectionDelay(1000)
                    .build()

                socket = IO.socket(serverUrl, options)

                socket?.on(Socket.EVENT_CONNECT) {
                    Log.d(TAG, "✅ Socket connected: ${socket?.id()}")

                    // Register user
                    val registerData = JSONObject().apply {
                        put("userId", userId)
                        put("userName", this@XaviaCallingService.userName)
                    }
                    socket?.emit("register-user", registerData)

                    listener?.onConnectionChange(true)
                    resolve.onSuccess(Unit)
                }

                socket?.on(Socket.EVENT_DISCONNECT) {
                    Log.d(TAG, "❌ Socket disconnected")
                    listener?.onConnectionChange(false)
                }

                socket?.on(Socket.EVENT_CONNECT_ERROR) { args ->
                    val error = args.getOrNull(0) as? Exception
                    Log.e(TAG, "Connection error: ${error?.message}")
                    listener?.onError("Connection failed: ${error?.message}")
                    reject.onFailure(error ?: Exception("Connection failed"))
                }

                // Setup event listeners
                setupSocketListeners()

                socket?.connect()

            } catch (error: Exception) {
                Log.e(TAG, "Connect error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Initialize WebRTC factory and components
     */
    private fun initializeWebRTC(context: Context) {
        if (peerConnectionFactory != null) return

        val options = PeerConnectionFactory.InitializationOptions.builder(context)
            .setEnableInternalTracer(true)
            .setFieldTrials("")
            .build()

        PeerConnectionFactory.initialize(options)

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(context, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(context))
            .setAudioDeviceModule(JavaAudioDeviceModule.create())
            .build()
    }

    /**
     * Setup all socket event listeners
     */
    private fun setupSocketListeners() {
        // Online users list
        socket?.on("users-online") { args ->
            val usersArray = (args.getOrNull(0) as? JSONArray) ?: JSONArray()
            val users = mutableListOf<Map<String, Any>>()
            for (i in 0 until usersArray.length()) {
                users.add(jsonToMap(usersArray.getJSONObject(i)))
            }
            Log.d(TAG, "📢 Online users: ${users.size}")
            listener?.onOnlineUsers(users)
        }

        // Incoming call invitation
        socket?.on("incoming-call") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val callerName = data["callerName"] ?: "Unknown"
            Log.d(TAG, "📞 Incoming call from: $callerName")
            listener?.onIncomingCall(data)
        }

        // Call accepted
        socket?.on("call-accepted") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val acceptedByName = data["acceptedByName"] ?: "Unknown"
            Log.d(TAG, "✅ Call accepted by: $acceptedByName")
            listener?.onCallAccepted(data)
        }

        // Call rejected
        socket?.on("call-rejected") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val rejectedByName = data["rejectedByName"] ?: "Unknown"
            Log.d(TAG, "❌ Call rejected by: $rejectedByName")
            listener?.onCallRejected(data)
        }

        // Call joined successfully
        socket?.on("call-joined") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val callId = data["callId"] as? String ?: ""
            @Suppress("UNCHECKED_CAST")
            val participants = (data["participants"] as? List<Map<String, Any>>) ?: emptyList()
            
            Log.d(TAG, "✅ Joined call: $callId")
            Log.d(TAG, "Other participants: ${participants.size}")

            // Parse ICE servers if provided
            iceServers = parseIceServers(data)

            // Create peer connections for existing participants
            participants.forEach { participant ->
                val participantId = participant["id"] as? String ?: return@forEach
                createPeerConnection(participantId, true)
            }
        }

        // New participant joined
        socket?.on("participant-joined") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val participantId = data["participantId"] as? String ?: ""
            val userName = data["userName"] ?: "Unknown"
            
            Log.d(TAG, "👤 Participant joined: $userName")
            
            if (participantId != currentParticipantId) {
                createPeerConnection(participantId, false)
            }

            listener?.onParticipantJoined(data)
        }

        // Participant left
        socket?.on("participant-left") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            val participantId = data["participantId"] as? String ?: ""
            
            Log.d(TAG, "👋 Participant left: $participantId")
            removePeerConnection(participantId)

            listener?.onParticipantLeft(data)
        }

        // WebRTC signaling
        socket?.on("signal") { args ->
            val data = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
            handleSignal(data)
        }

        // Error handling
        socket?.on("error") { args ->
            val message = (args.getOrNull(0) as? JSONObject)?.optString("message") ?: "Unknown error"
            Log.e(TAG, "❌ Server error: $message")
            listener?.onError(message)
        }
    }

    /**
     * Create a new call via REST API
     */
    fun createCall(
        callType: String = "video",
        isGroup: Boolean = false,
        maxParticipants: Int = 1000
    ): Promise {
        return Promise { resolve, reject ->
            try {
                val serverUrl = baseUrl ?: throw IllegalStateException("Server URL not set")
                
                val requestBody = JSONObject().apply {
                    put("callType", callType)
                    put("isGroup", isGroup)
                    put("maxParticipants", maxParticipants)
                }.toString().toRequestBody("application/json".toMediaType())

                val request = Request.Builder()
                    .url("$serverUrl/api/calls")
                    .post(requestBody)
                    .build()

                val response = httpClient.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                val data = JSONObject(responseBody).let { jsonToMap(it) }

                val success = data["success"] as? Boolean ?: false
                if (!success) {
                    val error = data["error"] as? String ?: "Failed to create call"
                    throw Exception(error)
                }

                val callId = data["callId"] as? String ?: ""
                Log.d(TAG, "✅ Call created: $callId")

                // Parse ICE servers
                iceServers = parseIceServers(data)

                resolve.onSuccess(data)

            } catch (error: Exception) {
                Log.e(TAG, "Create call error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Join an existing call
     */
    fun joinCall(callId: String): Promise {
        return Promise { resolve, reject ->
            try {
                val serverUrl = baseUrl ?: throw IllegalStateException("Server URL not set")
                val userId = this.userId ?: throw IllegalStateException("User ID not set")
                val userName = this.userName ?: throw IllegalStateException("User name not set")

                val joinUrl = "$serverUrl/api/calls/$callId/join"
                Log.d(TAG, "Joining call at: $joinUrl")

                val requestBody = JSONObject().apply {
                    put("userName", userName)
                    put("userId", userId)
                }.toString().toRequestBody("application/json".toMediaType())

                val request = Request.Builder()
                    .url(joinUrl)
                    .post(requestBody)
                    .build()

                val response = httpClient.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""
                val data = JSONObject(responseBody).let { jsonToMap(it) }

                val success = data["success"] as? Boolean ?: false
                if (!success) {
                    val error = data["error"] as? String ?: "Failed to join call"
                    throw Exception(error)
                }

                val joinedCallId = data["callId"] as? String ?: ""
                val participantId = data["participantId"] as? String ?: ""

                Log.d(TAG, "✅ Joined call via API: $joinedCallId")

                currentCallId = joinedCallId
                currentParticipantId = participantId
                iceServers = parseIceServers(data)

                // Get local media
                getLocalMedia()

                // Join via socket
                val joinData = JSONObject().apply {
                    put("callId", joinedCallId)
                    put("participantId", participantId)
                    put("userName", userName)
                }
                socket?.emit("join-call", joinData)

                resolve.onSuccess(data)

            } catch (error: Exception) {
                Log.e(TAG, "Join call error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Get local media stream
     */
    fun getLocalMedia(constraints: Map<String, Any> = emptyMap()): Promise {
        return Promise { resolve, reject ->
            try {
                val context = this.context ?: throw IllegalStateException("Context not initialized")
                val factory = peerConnectionFactory ?: throw IllegalStateException("PeerConnectionFactory not initialized")

                Log.d(TAG, "🎥 Getting local media...")

                // Create audio track
                val audioConstraints = AudioSourceConstraints.Builder().build()
                val audioSource = factory.createAudioSource(audioConstraints)
                audioTrack = factory.createAudioTrack("audio0", audioSource)

                // Create video track
                videoCapturer = createVideoCapturer(context)
                val videoConstraints = VideoConstraints()
                val videoSource = factory.createVideoSource(false)
                videoCapturer?.initialize(
                    localSurfaceTextureHelper ?: SurfaceTextureHelper.create("CaptureThread", null),
                    context,
                    videoSource.capturerObserver
                )
                videoTrack = factory.createVideoTrack("video0", videoSource)

                // Start capture
                videoCapturer?.startCapture(1280, 720, 30)

                // Create local stream
                localStream = factory.createLocalMediaStream("localstream").apply {
                    audioTrack?.let { addTrack(it) }
                    videoTrack?.let { addVideoTrack(it) }
                }

                Log.d(TAG, "✅ Local media obtained")

                listener?.onLocalStream(localStream!!)

                resolve.onSuccess(localStream)

            } catch (error: Exception) {
                Log.e(TAG, "Get local media error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Create a video capturer for Android
     */
    private fun createVideoCapturer(context: Context): VideoCapturer {
        val enumerator = Camera2Enumerator(context)
        val deviceNames = enumerator.deviceNames

        // Prefer front camera
        for (deviceName in deviceNames) {
            if (enumerator.isFrontFacing(deviceName)) {
                val videoCapturer = enumerator.createCapturer(deviceName, null)
                if (videoCapturer != null) return videoCapturer
            }
        }

        // Fall back to back camera
        for (deviceName in deviceNames) {
            if (!enumerator.isFrontFacing(deviceName)) {
                val videoCapturer = enumerator.createCapturer(deviceName, null)
                if (videoCapturer != null) return videoCapturer
            }
        }

        throw RuntimeException("No camera available")
    }

    /**
     * Create a new peer connection with a participant
     */
    fun createPeerConnection(participantId: String, isInitiator: Boolean): Promise {
        return Promise { resolve, reject ->
            try {
                Log.d(TAG, "🔗 Creating peer connection with $participantId, initiator: $isInitiator")

                val factory = peerConnectionFactory ?: throw IllegalStateException("PeerConnectionFactory not initialized")

                val iceServerList = iceServers ?: listOf(
                    PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302")).build()
                )

                val rtcConfig = PeerConnection.RTCConfiguration(iceServerList).apply {
                    bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                    rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                }

                val pc = factory.createPeerConnection(rtcConfig, PeerConnectionObserver(participantId))
                    ?: throw RuntimeException("Failed to create PeerConnection")

                peerConnections[participantId] = pc

                // Add local stream tracks
                localStream?.let { stream ->
                    stream.audioTracks.forEach { track ->
                        pc.addTrack(track, listOf("localstream"))
                        Log.d(TAG, "➕ Added local audio track")
                    }
                    stream.videoTracks.forEach { track ->
                        pc.addTrack(track, listOf("localstream"))
                        Log.d(TAG, "➕ Added local video track")
                    }
                }

                // If initiator, create and send offer
                if (isInitiator) {
                    val mediaConstraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                    }

                    pc.createOffer(SDPObserver(participantId, isAnswer = false) { sdp ->
                        pc.setLocalDescription(SDPObserver(participantId) {}, sdp)
                        Log.d(TAG, "📤 Sending offer to $participantId")

                        val signalData = JSONObject().apply {
                            put("callId", currentCallId)
                            put("targetId", participantId)
                            put("signal", JSONObject().apply {
                                put("sdp", sdp.description)
                                put("type", sdp.type.name.lowercase())
                            })
                            put("type", "offer")
                        }
                        socket?.emit("signal", signalData)
                    }, mediaConstraints)
                }

                resolve.onSuccess(pc)

            } catch (error: Exception) {
                Log.e(TAG, "Create peer connection error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Handle incoming WebRTC signals
     */
    private fun handleSignal(data: Map<String, Any>) {
        val fromId = data["fromId"] as? String ?: return
        val signalData = data["signal"] as? Map<String, Any> ?: return
        val type = data["type"] as? String ?: return

        Log.d(TAG, "📡 Received signal from $fromId: $type")

        var pc = peerConnections[fromId]

        // Create peer connection if doesn't exist
        if (pc == null) {
            val promise = createPeerConnection(fromId, false)
            promise.onSuccess {
                pc = peerConnections[fromId]
                processSignal(pc!!, fromId, signalData, type)
            }
            promise.onFailure { error ->
                Log.e(TAG, "Failed to create peer connection: ${error.message}")
            }
            return
        }

        processSignal(pc!!, fromId, signalData, type)
    }

    /**
     * Process received signal (offer, answer, or ICE candidate)
     */
    private fun processSignal(
        pc: PeerConnection,
        fromId: String,
        signalData: Map<String, Any>,
        type: String
    ) {
        try {
            when (type) {
                "offer" -> {
                    val sdpStr = signalData["sdp"] as? String ?: return
                    val sdpType = signalData["type"] as? String ?: "offer"

                    val offer = SessionDescription(
                        SessionDescription.Type.OFFER,
                        sdpStr
                    )
                    pc.setRemoteDescription(SDPObserver(fromId), offer)

                    val mediaConstraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                    }

                    pc.createAnswer(SDPObserver(fromId, isAnswer = true) { sdp ->
                        pc.setLocalDescription(SDPObserver(fromId) {}, sdp)
                        Log.d(TAG, "📤 Sending answer to $fromId")

                        val signalMsg = JSONObject().apply {
                            put("callId", currentCallId)
                            put("targetId", fromId)
                            put("signal", JSONObject().apply {
                                put("sdp", sdp.description)
                                put("type", sdp.type.name.lowercase())
                            })
                            put("type", "answer")
                        }
                        socket?.emit("signal", signalMsg)
                    }, mediaConstraints)
                }

                "answer" -> {
                    val sdpStr = signalData["sdp"] as? String ?: return
                    val answer = SessionDescription(
                        SessionDescription.Type.ANSWER,
                        sdpStr
                    )
                    pc.setRemoteDescription(SDPObserver(fromId), answer)
                }

                "ice-candidate" -> {
                    val candidate = signalData["candidate"] as? String ?: return
                    val sdpMid = signalData["sdpMid"] as? String ?: ""
                    val sdpMLineIndex = (signalData["sdpMLineIndex"] as? Number)?.toInt() ?: 0

                    val iceCandidate = IceCandidate(sdpMid, sdpMLineIndex, candidate)
                    pc.addIceCandidate(iceCandidate)
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Handle signal error: ${error.message}")
        }
    }

    /**
     * Remove peer connection
     */
    fun removePeerConnection(participantId: String) {
        val pc = peerConnections[participantId]
        if (pc != null) {
            pc.close()
            peerConnections.remove(participantId)
        }

        val stream = remoteStreams[participantId]
        if (stream != null) {
            remoteStreams.remove(participantId)
            listener?.onRemoteStreamRemoved(participantId)
        }
    }

    /**
     * Send call invitation to a user
     */
    fun sendCallInvitation(targetUserId: String, callId: String, callType: String): Promise {
        return Promise { resolve, reject ->
            try {
                socket?.emit("send-call-invitation", JSONObject().apply {
                    put("targetUserId", targetUserId)
                    put("callId", callId)
                    put("callType", callType)
                    put("callerId", userId)
                    put("callerName", userName)
                }, io.socket.emitter.Emitter.Listener { args ->
                    val response = (args.getOrNull(0) as? JSONObject)?.let { jsonToMap(it) } ?: emptyMap()
                    val success = response["success"] as? Boolean ?: false
                    if (success) {
                        resolve.onSuccess(response)
                    } else {
                        val error = response["error"] as? String ?: "Failed to send invitation"
                        reject.onFailure(Exception(error))
                    }
                })
            } catch (error: Exception) {
                Log.e(TAG, "Send call invitation error: ${error.message}")
                reject.onFailure(error)
            }
        }
    }

    /**
     * Accept an incoming call
     */
    fun acceptCall(callId: String, callerId: String) {
        socket?.emit("accept-call", JSONObject().apply {
            put("callId", callId)
            put("callerId", callerId)
        })
    }

    /**
     * Reject an incoming call
     */
    fun rejectCall(callId: String, callerId: String) {
        socket?.emit("reject-call", JSONObject().apply {
            put("callId", callId)
            put("callerId", callerId)
        })
    }

    /**
     * Leave the current call
     */
    fun leaveCall() {
        if (currentCallId != null) {
            Log.d(TAG, "👋 Leaving call: $currentCallId")

            socket?.emit("leave-call", JSONObject().apply {
                put("callId", currentCallId)
                put("reason", "left")
            })

            // Close all peer connections
            peerConnections.forEach { (_, pc) -> pc.close() }
            peerConnections.clear()
            remoteStreams.clear()

            // Stop local stream
            localStream?.let { stream ->
                stream.audioTracks.forEach { it.dispose() }
                stream.videoTracks.forEach { it.dispose() }
            }
            localStream = null

            // Stop video capturer
            try {
                videoCapturer?.stopCapture()
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping video capturer: ${e.message}")
            }

            currentCallId = null
            currentParticipantId = null
        }
    }

    /**
     * Toggle audio on/off
     */
    fun toggleAudio(enabled: Boolean) {
        audioTrack?.setEnabled(enabled)
        Log.d(TAG, "🎤 Audio: ${if (enabled) "enabled" else "disabled"}")
    }

    /**
     * Toggle video on/off
     */
    fun toggleVideo(enabled: Boolean) {
        videoTrack?.setEnabled(enabled)
        Log.d(TAG, "📹 Video: ${if (enabled) "enabled" else "disabled"}")
    }

    /**
     * Disconnect from server and clean up
     */
    fun disconnect() {
        leaveCall()
        socket?.disconnect()
        socket = null
    }

    /**
     * Parse ICE servers from response data
     */
    private fun parseIceServers(data: Map<String, Any>): List<PeerConnection.IceServer> {
        return try {
            @Suppress("UNCHECKED_CAST")
            val config = data["config"] as? Map<String, Any> ?: return listOf(
                PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302")).build()
            )
            
            @Suppress("UNCHECKED_CAST")
            val iceServersData = config["iceServers"] as? List<Map<String, Any>> ?: return listOf(
                PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302")).build()
            )

            iceServersData.mapNotNull { serverData ->
                @Suppress("UNCHECKED_CAST")
                val urls = serverData["urls"] as? List<String> ?: return@mapNotNull null
                PeerConnection.IceServer.builder(urls).build()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing ICE servers: ${e.message}")
            listOf(PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302")).build())
        }
    }

    /**
     * Convert JSONObject to Map
     */
    private fun jsonToMap(json: JSONObject): Map<String, Any> {
        val map = mutableMapOf<String, Any>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.opt(key)
            when (value) {
                is JSONObject -> map[key] = jsonToMap(value)
                is JSONArray -> map[key] = jsonArrayToList(value)
                else -> if (value != null) map[key] = value
            }
        }
        return map
    }

    /**
     * Convert JSONArray to List
     */
    private fun jsonArrayToList(array: JSONArray): List<Any> {
        val list = mutableListOf<Any>()
        for (i in 0 until array.length()) {
            val value = array.opt(i)
            when (value) {
                is JSONObject -> list.add(jsonToMap(value))
                is JSONArray -> list.add(jsonArrayToList(value))
                else -> if (value != null) list.add(value)
            }
        }
        return list
    }

    /**
     * PeerConnection observer
     */
    private inner class PeerConnectionObserver(private val participantId: String) :
        PeerConnection.Observer {

        override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}

        override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {
            Log.d(TAG, "ICE connection state with $participantId: $p0")
        }

        override fun onConnectionChange(p0: PeerConnection.PeerConnectionState?) {
            Log.d(TAG, "Connection state with $participantId: $p0")
        }

        override fun onStandardizedIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}

        override fun onConnectionStateChange(p0: PeerConnection.PeerConnectionState?) {}

        override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}

        override fun onIceCandidate(iceCandidate: IceCandidate?) {
            if (iceCandidate != null) {
                Log.d(TAG, "📡 Sending ICE candidate to $participantId")
                socket?.emit("signal", JSONObject().apply {
                    put("callId", currentCallId)
                    put("targetId", participantId)
                    put("signal", JSONObject().apply {
                        put("candidate", iceCandidate.candidate)
                        put("sdpMid", iceCandidate.sdpMid)
                        put("sdpMLineIndex", iceCandidate.sdpMLineIndex)
                    })
                    put("type", "ice-candidate")
                })
            }
        }

        override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}

        override fun onAddStream(p0: MediaStream?) {}

        override fun onRemoveStream(p0: MediaStream?) {}

        override fun onAddTrack(rtpReceiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
            if (mediaStreams != null && mediaStreams.isNotEmpty()) {
                val remoteStream = mediaStreams[0]
                remoteStreams[participantId] = remoteStream
                Log.d(TAG, "📥 Received remote track from $participantId")
                listener?.onRemoteStream(participantId, remoteStream)
            }
        }

        override fun onRemoveTrack(p0: RtpReceiver?) {}

        override fun onDataChannel(p0: DataChannel?) {}

        override fun onRenegotiationNeeded() {}

        override fun onAddIceCandidate(p0: IceCandidate?) {}

        override fun onRemoveIceCandidates(p0: Array<out IceCandidate>?) {}

        override fun onSetSuccess() {}

        override fun onCreateSuccess(p0: SessionDescription?) {}

        override fun onSetFailure(p0: String?) {}

        override fun onCreateFailure(p0: String?) {}
    }

    /**
     * SDP Observer for handling SDP operations
     */
    private inner class SDPObserver(
        private val participantId: String,
        private val isAnswer: Boolean = false,
        private val onSuccess: ((SessionDescription) -> Unit)? = null
    ) : PeerConnection.SdpObserver {

        override fun onCreateSuccess(sessionDescription: SessionDescription?) {
            if (sessionDescription != null) {
                onSuccess?.invoke(sessionDescription)
            }
        }

        override fun onSetSuccess() {
            Log.d(TAG, "SDP set successfully for $participantId")
        }

        override fun onCreateFailure(error: String?) {
            Log.e(TAG, "Failed to create ${if (isAnswer) "answer" else "offer"}: $error")
        }

        override fun onSetFailure(error: String?) {
            Log.e(TAG, "Failed to set SDP: $error")
        }
    }
}

/**
 * Promise-like wrapper for async operations
 */
class Promise(private val executor: (Resolve, Reject) -> Unit) {
    private var successCallback: ((Any?) -> Unit)? = null
    private var errorCallback: ((Exception) -> Unit)? = null

    init {
        executor(Resolve(this), Reject(this))
    }

    fun onSuccess(callback: (Any?) -> Unit): Promise {
        successCallback = callback
        return this
    }

    fun onFailure(callback: (Exception) -> Unit): Promise {
        errorCallback = callback
        return this
    }

    internal fun resolveSuccess(result: Any?) {
        successCallback?.invoke(result)
    }

    internal fun resolveFailure(error: Exception) {
        errorCallback?.invoke(error)
    }

    class Resolve(private val promise: Promise) {
        fun onSuccess(result: Any?) {
            promise.resolveSuccess(result)
        }
    }

    class Reject(private val promise: Promise) {
        fun onFailure(error: Exception) {
            promise.resolveFailure(error)
        }
    }
}
