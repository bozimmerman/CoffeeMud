package com.planet_ink.coffee_mud.Items.interfaces;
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
/*
   Copyright 2005-2026 Bo Zimmerman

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
 * An InnKey is a door key that can fly back into the inventory of its
 * shopkeeper when its time is up.
 * @see DoorKey
 * @author Bo Zimmerman
 *
 */
public interface InnKey extends DoorKey
{
	/**
	 * Return this key to its shopkeeper
	 * @param sk the shopkeeper to return this key to.
	 */
	public void hangOnRack(ShopKeeper sk);

	/**
	 * Returns the room id this key rents, if any.
	 * @return the room id this key rents, or empty string
	 */
	public String getRoomID();

	/**
	 * Sets the room id this key rents.
	 * @param roomID the room id this key rents
	 */
	public void setRoomID(String roomID);

	/**
	 * Returns the shopkeeper that owns this inn key.
	 * @return the shopkeeper that owns this inn key
	 */
	public ShopKeeper getInnkeeper();
}
