package com.xavia.calling.sdk

import org.webrtc.MediaStream

/**
 * Listener interface for WebRTC events and callbacks
 * Implement this interface to receive updates from XaviaCallingService
 */
interface XaviaCallingListener {
    /**
     * Called when socket connection state changes
     * @param connected true if connected, false if disconnected
     */
    fun onConnectionChange(connected: Boolean)

    /**
     * Called when local media stream is ready
     * @param stream The local MediaStream with audio/video tracks
     */
    fun onLocalStream(stream: MediaStream)

    /**
     * Called when a remote participant's media stream is available
     * @param participantId The ID of the remote participant
     * @param stream The remote MediaStream
     */
    fun onRemoteStream(participantId: String, stream: MediaStream)

    /**
     * Called when a remote participant's media stream is removed
     * @param participantId The ID of the participant
     */
    fun onRemoteStreamRemoved(participantId: String)

    /**
     * Called when list of online users is received
     * @param users List of online user objects with id, name, etc.
     */
    fun onOnlineUsers(users: List<Map<String, Any>>)

    /**
     * Called when an incoming call invitation is received
     * @param callData Map containing callerId, callerName, callId, callType, etc.
     */
    fun onIncomingCall(callData: Map<String, Any>)

    /**
     * Called when a call invitation is accepted by the recipient
     * @param callData Map containing acceptedByName, callId, participantId, etc.
     */
    fun onCallAccepted(callData: Map<String, Any>)

    /**
     * Called when a call invitation is rejected
     * @param callData Map containing rejectedByName, callId, reason, etc.
     */
    fun onCallRejected(callData: Map<String, Any>)

    /**
     * Called when a new participant joins the call
     * @param participantData Map containing participantId, userName, etc.
     */
    fun onParticipantJoined(participantData: Map<String, Any>)

    /**
     * Called when a participant leaves the call
     * @param participantData Map containing participantId, etc.
     */
    fun onParticipantLeft(participantData: Map<String, Any>)

    /**
     * Called when an error occurs
     * @param errorMessage Description of the error
     */
    fun onError(errorMessage: String)
}
