package com.planet_ink.coffee_mud.Locales.interfaces;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.util.*;

/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/
/**
 * A Room which stands in for a room that exists on  another mud.  
 * It keeps the ledger of what has arrived from elsewhere, so
 * that mobs, items, and players which arrive separately can be tied back
 * together.
 *
 * @see com.planet_ink.coffee_mud.core.interfaces.ForeignObject
 *
 * @author Bo Zimmerman
 *
 */
public interface ForeignLocale extends Room
{

	/**
	 * Returns the name by which the given object is known to the given mud,
	 * which is its database id if it has one, and a made-up name that stays
	 * with it for the life of the ledger otherwise.
	 *
	 * @param E the object to identify
	 * @param host the mud the name is needed for
	 * @param port the mud the name is needed for
	 * @return the name by which the object is known to that mud
	 */
	public String transferID(final Environmental E, final String host, final int port);

	/**
	 * Records that the given object has arrived from the given mud, and
	 * remembers any database id it arrived without one.
	 *
	 * @see ForeignLocale#linkArrival(Room, Environmental, String, int, MiniJSON.JSONObject, boolean)
	 *
	 * @param E the object that has just been created here
	 * @param host the mud it came from
	 * @param port the mud it came from
	 * @param doc the transfer document that carried it
	 * @throws MiniJSON.MJSONException if the document is unreadable
	 */
	public void registerArrival(final Environmental E, final String host, final int port, final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException;

	/**
	 * Records the tie, if any, that the given object claims to a mount or
	 * rider that may have arrived before it, or may not have arrived at all.
	 *
	 * @see ForeignLocale#dbID(Environmental)
	 *
	 * @param doc the transfer document to write the tie into
	 * @param E the object whose tie is wanted
	 * @param host the mud it is going to
	 * @param port the mud it is going to
	 * @return true if a tie was written
	 */
	public boolean putMountTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port);

	/**
	 * Records the tie, if any, that the given object claims to a vessel it is
	 * aboard, so that it can be put back aboard that same vessel on the far
	 * mud instead of being dropped in the room the vessel is in.
	 *
	 * @see ForeignLocale#putMountTie(MiniJSON.JSONObject, Environmental, String, int)
	 *
	 * @param doc the transfer document to write the tie into
	 * @param E the object whose tie is wanted
	 * @param host the mud it is going to
	 * @param port the mud it is going to
	 * @return true if a tie was written
	 * @throws MiniJSON.MJSONException if the document is unreadable
	 */
	public boolean putAboardTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port) throws MiniJSON.MJSONException;

	/**
	 * Finds the room the given object belongs in on this side: the deck of the
	 * vessel named in its transfer document if it came from aboard one, and the
	 * room it would otherwise have arrived in if not.
	 *
	 * @see ForeignLocale#putAboardTie(MiniJSON.JSONObject, Environmental, String, int)
	 *
	 * @param R the room the object would otherwise arrive in
	 * @param doc the transfer document that carried it
	 * @return the room the object belongs in
	 * @throws MiniJSON.MJSONException if the document is unreadable
	 */
	public Room aboardRoom(final Room R, final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException;

	/**
	 * Ties the given object to its leader and its mount as they are named in
	 * the transfer document that carried it, standing in for either of them
	 * if they have not arrived yet, and handing over to them if they have.
	 *
	 * @see ForeignLocale#registerArrival(Environmental, String, int, MiniJSON.JSONObject)
	 *
	 * @param R the room the object has arrived in
	 * @param E the object that has just been created here
	 * @param host the mud it came from
	 * @param port the mud it came from
	 * @param doc the transfer document that carried it
	 * @param floating true to leave a stand-in in its collections, false to leave the tie undone
	 * @throws MiniJSON.MJSONException if the document is unreadable
	 */
	public void linkArrival(final Room R, final Environmental E, final String host, final int port, final MiniJSON.JSONObject doc, final boolean floating) throws MiniJSON.MJSONException;

	/**
	 * Marks the hand over that the given acknowledgement answers as completed,
	 * and remembers the name the far mud gave the object it received.
	 *
	 * @see ForeignLocale#transferID(Environmental, String, int)
	 *
	 * @param doc the acknowledgement document
	 * @throws MiniJSON.MJSONException if the document is unreadable
	 */
	public void receivedAck(final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException;
}
